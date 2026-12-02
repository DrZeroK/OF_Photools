#include "console.h"
#include "radio.h"
#include "relay.h"
#include "saver.h"
#include "ui_assets.h"
#include "bsp/esp-bsp.h"
#include "driver/i2c_master.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "lvgl.h"
#include "nvs_flash.h"
#include "qmi8658.h"
#include <math.h>
#include <stdio.h>
#include <string.h>

enum { BRIGHTNESS_MIN = 1, SAVER_SECONDS = 30, MAX_STATUS = 120 };
enum {
    ACCENT = 0xb92124, ACCENT_SOFT = 0xffdad7, INK = 0x202024,
    MUTED = 0x59565f, SURFACE = 0xffffff, TRACK = 0xf5f4f7, SWITCH_OFF = 0xdad8df,
    NAV_HEIGHT = 54, FORM_HEIGHT = 312,
};

typedef struct {
    uint8_t version;
    uint8_t count;
    uint8_t scope;
    uint8_t idle_minutes;
    uint8_t restore;
    char saver[32];
    Light lights[LIGHT_LIMIT];
} Settings;

typedef struct {
    lv_obj_t *power;
    lv_obj_t *slider;
    lv_obj_t *value;
    lv_obj_t *status;
    bool alternate;
    bool dragging;
    uint32_t last_tap;
} Card;

static Settings settings = {.version = 1, .restore = 1, .saver = "LightHub"};
static Lamp lamps[LIGHT_LIMIT];
static uint8_t pending[LIGHT_LIMIT];
static int8_t failure[LIGHT_LIMIT];
static Card cards[LIGHT_LIMIT];
static size_t lamp_count;
static nvs_handle_t store;
static bool can_save, dirty, scan_requested, shutting_down, asleep, imu_ready;
static Scope scope;
static uintptr_t camera_job;
static bool phone_mode, phone_ready, phone_list_received, requested_phone_mode;
static Lamp direct_lamps[LIGHT_LIMIT];
static size_t direct_count;
static uint8_t relay_seq;
static uint8_t relay_caps[LIGHT_LIMIT];
static uint16_t relay_min[LIGHT_LIMIT], relay_max[LIGHT_LIMIT];
static lv_obj_t *status, *list, *saver_overlay, *add_text, *saver_text;
static uint32_t revision[LIGHT_LIMIT];
static int64_t activity_us, edited_us;
static qmi8658_dev_t imu;
static char message[MAX_STATUS] = "扫描直连灯，或在「我的」添加广播灯。";
static i2c_master_dev_handle_t pmu;

static void note(const char *text)
{
    snprintf(message, sizeof(message), "%s", text);
    if (status) {
        lv_label_set_text(status, message);
    }
}

static void edited(void)
{
    dirty = true;
    edited_us = esp_timer_get_time();
}

static void load_settings(void)
{
    if (nvs_open("console", NVS_READWRITE, &store) != ESP_OK) {
        return;
    }
    can_save = true;
    Settings saved;
    size_t size = sizeof(saved);
    if (nvs_get_blob(store, "settings", &saved, &size) != ESP_OK || size != sizeof(saved) ||
        saved.version != 1 || saved.count > LIGHT_LIMIT || saved.scope > LTF_ONLY ||
        saved.idle_minutes > 30 || saved.restore > 1 ||
        !memchr(saved.saver, '\0', sizeof(saved.saver))) {
        return;
    }
    for (size_t i = 0; i < saved.count; i++) {
        if (!light_valid(&saved.lights[i])) {
            return;
        }
        lamps[i].light = saved.lights[i];
        if (!saved.restore) {
            lamps[i].light.brightness = 50;
            lamps[i].light.kelvin = 5600;
            lamps[i].light.hue = 0;
            lamps[i].light.color = false;
        }
    }
    settings = saved;
    scope = saved.scope;
    lamp_count = saved.count;
}

static bool save_settings(void)
{
    settings.count = phone_mode ? direct_count : lamp_count;
    settings.scope = scope;
    for (size_t i = 0; i < settings.count; i++) {
        settings.lights[i] = phone_mode ? direct_lamps[i].light : lamps[i].light;
    }
    return can_save && nvs_set_blob(store, "settings", &settings, sizeof(settings)) == ESP_OK &&
           nvs_commit(store) == ESP_OK;
}

static void queue_change(size_t index, Change change)
{
    pending[index] |= 1u << change;
    failure[index] = 0;
    revision[index]++;
    ESP_LOGD("console", "input index=%u change=%d t=%lld", (unsigned)index, change,
             (long long)esp_timer_get_time());
}

static void queue_power(size_t index)
{
    pending[index] &= 1u << BIND;
    queue_change(index, POWER);
    if (lamps[index].on && !phone_mode && lamps[index].light.link == GC) {
        queue_change(index, lamps[index].light.color ? COLOR : TEMPERATURE);
        if (!lamps[index].light.color) {
            queue_change(index, BRIGHTNESS);
        }
    }
}

static void show_home(void);
static void show_settings(lv_event_t *event);
static void show_saver(void);
static void close_settings(lv_event_t *event);

static void touch(void)
{
    activity_us = esp_timer_get_time();
    if (saver_overlay) {
        lv_obj_set_hidden(saver_overlay, true);
    }
}

static lv_obj_t *button(lv_obj_t *parent, const char *text, lv_event_cb_t callback, void *data)
{
    lv_obj_t *object = lv_button_create(parent);
    lv_obj_set_height(object, 41);
    lv_obj_set_style_radius(object, LV_RADIUS_CIRCLE, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(TRACK), 0);
    lv_obj_set_style_text_color(object, lv_color_hex(INK), 0);
    lv_obj_set_style_shadow_width(object, 0, 0);
    lv_obj_add_event_cb(object, callback, LV_EVENT_CLICKED, data);
    lv_obj_t *label = lv_label_create(object);
    lv_label_set_text(label, text);
    lv_obj_center(label);
    return object;
}

static lv_obj_t *caption(lv_obj_t *parent, const char *text, unsigned color)
{
    lv_obj_t *label = lv_label_create(parent);
    lv_label_set_text(label, text);
    lv_obj_set_style_text_color(label, lv_color_hex(color), 0);
    return label;
}

static void navigation(lv_obj_t *parent, bool settings_selected)
{
    lv_obj_t *bar = lv_obj_create(parent);
    lv_obj_set_size(bar, lv_pct(100), NAV_HEIGHT);
    lv_obj_align(bar, LV_ALIGN_BOTTOM_MID, 0, 0);
    lv_obj_set_scrollable(bar, false);
    lv_obj_set_style_border_width(bar, 0, 0);
    lv_obj_set_style_radius(bar, 0, 0);
    lv_obj_set_style_bg_color(bar, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_pad_all(bar, 4, 0);
    lv_obj_set_flex_flow(bar, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(bar, LV_FLEX_ALIGN_SPACE_EVENLY, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_t *lights = button(bar, LV_SYMBOL_LIST "  灯光控制", close_settings, NULL);
    lv_obj_t *settings_tab = button(bar, LV_SYMBOL_SETTINGS "  我的", show_settings, NULL);
    lv_obj_set_width(lights, 164);
    lv_obj_set_width(settings_tab, 164);
    lv_obj_t *active = settings_selected ? settings_tab : lights;
    lv_obj_t *inactive = settings_selected ? lights : settings_tab;
    lv_obj_set_style_bg_color(active, lv_color_hex(ACCENT_SOFT), 0);
    lv_obj_set_style_text_color(active, lv_color_hex(ACCENT), 0);
    lv_obj_set_style_bg_color(inactive, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_text_color(inactive, lv_color_hex(MUTED), 0);
    lv_obj_set_clickable(active, false);
}

static void card_status(size_t index)
{
    Card *card = &cards[index];
    const bool on = lamps[index].on;
    lv_obj_set_state(card->power, LV_STATE_CHECKED, on);
    lv_label_set_text(card->status, failure[index] ? "点开关重试" : pending[index] ? "发送中" : "");
    lv_obj_set_style_text_color(card->status, lv_color_hex(failure[index] ? ACCENT : MUTED), 0);
    lv_obj_set_style_bg_color(card->slider, lv_color_hex(on ? ACCENT_SOFT : SWITCH_OFF), LV_PART_INDICATOR);
}

static void card_update(size_t index)
{
    Card *card = &cards[index];
    if (!card->power) {
        return;
    }
    const Lamp *lamp = &lamps[index];
    card_status(index);
    if (card->alternate && phone_mode && !lamp->light.color && !(relay_caps[index] & 2u)) {
        card->alternate = false;
    }
    if (card->alternate && lamp->light.color) {
        lv_slider_set_range(card->slider, 0, 359);
        lv_slider_set_value(card->slider, lamp->light.hue, LV_ANIM_OFF);
        lv_label_set_text_fmt(card->value, "色相  %u°", lamp->light.hue);
    } else if (card->alternate) {
        int min = phone_mode ? relay_min[index] : 2700;
        int max = phone_mode ? relay_max[index] : 6500;
        lv_slider_set_range(card->slider, min, max);
        lv_slider_set_value(card->slider, lamp->light.kelvin, LV_ANIM_OFF);
        lv_label_set_text_fmt(card->value, "色温  %u K", lamp->light.kelvin);
    } else {
        lv_slider_set_range(card->slider, BRIGHTNESS_MIN, 100);
        lv_slider_set_value(card->slider, lamp->light.brightness, LV_ANIM_OFF);
        lv_label_set_text_fmt(card->value, "%u%%", lamp->light.brightness);
    }
}

static void toggle_light(lv_event_t *event)
{
    touch();
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    if (shutting_down) {
        card_status(index);
        return;
    }
    if (!failure[index]) {
        set_power(&lamps[index], !lamps[index].on);
    }
    queue_power(index);
    card_update(index);
}

static void bind_light(lv_event_t *event)
{
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    if (!shutting_down && lamps[index].light.link == GC) {
        touch();
        queue_change(index, BIND);
        note("正在绑定。请仅让目标影器灯进入配对。");
    }
}

static void card_tap(lv_event_t *event)
{
    touch();
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    Card *card = &cards[index];
    uint32_t now = lv_tick_get();
    if (card->last_tap && now - card->last_tap <= 350) {
        card->alternate = !card->alternate;
        card->last_tap = 0;
        card_update(index);
    } else {
        card->last_tap = now;
    }
}

static void change_color(lv_event_t *event)
{
    touch();
    if (shutting_down) {
        return;
    }
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    Light *light = &lamps[index].light;
    light->color = !light->color;
    if (lamps[index].on) {
        pending[index] &= (1u << POWER) | (1u << BIND);
        queue_change(index, light->color ? COLOR : TEMPERATURE);
        if (!light->color) {
            queue_change(index, BRIGHTNESS);
        }
    }
    edited();
    lv_label_set_text(lv_obj_get_child(lv_event_get_target(event), 0), light->color ? "彩光" : "白光");
    card_update(index);
}

static void slider_event(lv_event_t *event)
{
    lv_event_code_t code = lv_event_get_code(event);
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    Card *card = &cards[index];
    if (code == LV_EVENT_PRESSED) {
        touch();
        card->dragging = true;
    } else if (code == LV_EVENT_RELEASED || code == LV_EVENT_PRESS_LOST) {
        card->dragging = false;
    } else if (code == LV_EVENT_VALUE_CHANGED && card->dragging && !shutting_down) {
        touch();
        Lamp *lamp = &lamps[index];
        int value = lv_slider_get_value(card->slider);
        Change change = BRIGHTNESS;
        if (!card->alternate) {
            lamp->light.brightness = value;
            lv_label_set_text_fmt(card->value, "%d%%", value);
        } else if (lamp->light.color) {
            lamp->light.hue = value;
            change = COLOR;
            lv_label_set_text_fmt(card->value, "色相  %d°", value);
        } else {
            int kelvin = (value + 50) / 100 * 100;
            int min = phone_mode ? relay_min[index] : 2700;
            int max = phone_mode ? relay_max[index] : 6500;
            lamp->light.kelvin = kelvin < min ? min : kelvin > max ? max : kelvin;
            change = TEMPERATURE;
            lv_label_set_text_fmt(card->value, "色温  %u K", lamp->light.kelvin);
        }
        if (lamp->on) {
            queue_change(index, change);
        }
        edited();
    }
}

static void make_card(size_t index)
{
    Lamp *lamp = &lamps[index];
    Card *card = &cards[index];
    void *key = (void *)(uintptr_t)index;
    lv_obj_t *object = lv_obj_create(list);
    lv_obj_set_size(object, lv_pct(100), 112);
    lv_obj_set_scrollable(object, false);
    lv_obj_set_style_pad_all(object, 12, 0);
    lv_obj_set_style_radius(object, 22, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_border_width(object, 0, 0);
    lv_obj_t *tile = lv_obj_create(object);
    lv_obj_set_size(tile, 76, 42);
    lv_obj_set_style_pad_all(tile, 0, 0);
    lv_obj_set_style_radius(tile, 12, 0);
    lv_obj_set_style_bg_color(tile, lv_color_hex(TRACK), 0);
    lv_obj_set_style_border_width(tile, 0, 0);
    lv_obj_set_scrollable(tile, false);
    lv_obj_set_clickable(tile, false);
    const lv_image_dsc_t *logo = ui_brand_logo(lamp->light.link);
    if (logo) {
        lv_obj_t *image = lv_image_create(tile);
        lv_image_set_src(image, logo);
        lv_obj_center(image);
    } else {
        lv_obj_center(caption(tile, LV_SYMBOL_CHARGE, MUTED));
    }
    const char *name_text = lamp->light.name;
    if (phone_mode && (lamp->light.link == GC || lamp->light.link == LTF) &&
        name_text[0] && name_text[1] == ' ') {
        name_text += 2;
    }
    lv_obj_t *name = caption(object, name_text, INK);
    lv_obj_set_width(name, lamp->light.color_capable ? 132 : 218);
    lv_obj_align(name, LV_ALIGN_TOP_LEFT, 88, -2);
    lv_label_set_long_mode(name, LV_LABEL_LONG_DOT);
    const char *connection = phone_mode ? "手机转发" : lamp->light.link == LTF ? "蓝牙直连" : "蓝牙广播";
    lv_obj_align(caption(object, connection, MUTED), LV_ALIGN_TOP_LEFT, 88, 20);
    lv_obj_add_event_cb(object, card_tap, LV_EVENT_SHORT_CLICKED, key);
    if (!phone_mode && lamp->light.link == GC) {
        lv_obj_add_event_cb(object, bind_light, LV_EVENT_LONG_PRESSED, key);
    }
    card->status = caption(object, "", MUTED);
    lv_obj_align(card->status, LV_ALIGN_BOTTOM_RIGHT, 0, -36);
    card->power = lv_switch_create(object);
    lv_obj_set_size(card->power, 55, 34);
    lv_obj_align(card->power, LV_ALIGN_BOTTOM_RIGHT, 0, 0);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(SWITCH_OFF), LV_PART_MAIN);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(ACCENT), LV_PART_INDICATOR | LV_STATE_CHECKED);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(SURFACE), LV_PART_KNOB);
    lv_obj_set_ext_click_area(card->power, 6);
    lv_obj_add_event_cb(card->power, toggle_light, LV_EVENT_VALUE_CHANGED, key);
    if (lamp->light.color_capable) {
        lv_obj_t *color = button(object, lamp->light.color ? "彩光" : "白光", change_color, key);
        lv_obj_set_height(color, 32);
        lv_obj_align(color, LV_ALIGN_TOP_RIGHT, 0, 0);
    }
    card->slider = lv_slider_create(object);
    lv_obj_set_size(card->slider, 236, 34);
    lv_obj_align(card->slider, LV_ALIGN_BOTTOM_LEFT, 0, 0);
    lv_obj_set_style_radius(card->slider, 10, LV_PART_MAIN);
    lv_obj_set_style_radius(card->slider, 10, LV_PART_INDICATOR);
    lv_obj_set_style_bg_color(card->slider, lv_color_hex(TRACK), LV_PART_MAIN);
    lv_obj_set_style_bg_opa(card->slider, LV_OPA_TRANSP, LV_PART_KNOB);
    lv_obj_set_style_outline_opa(card->slider, LV_OPA_TRANSP, LV_PART_KNOB);
    lv_obj_set_ext_click_area(card->slider, 6);
    card->value = caption(card->slider, "", INK);
    lv_obj_align(card->value, LV_ALIGN_LEFT_MID, 12, 0);
    lv_obj_add_event_cb(card->slider, slider_event, LV_EVENT_ALL, key);
    card_update(index);
}

static void global_control(lv_event_t *event)
{
    touch();
    if (shutting_down) {
        return;
    }
    bool turn_on = lv_event_get_user_data(event) != NULL;
    for (size_t i = 0; i < lamp_count; i++) {
        if (in_scope(lamps[i].light.link, scope)) {
            set_power(&lamps[i], turn_on);
            queue_power(i);
            card_update(i);
        }
    }
}

static void request_scan(lv_event_t *event)
{
    (void)event;
    touch();
    if (!scan_requested && !shutting_down) {
        scan_requested = true;
        note(phone_mode ? "正在读取手机灯具列表…" : "正在扫描 MODE1 直连灯…");
    }
}

static void wake_saver(lv_event_t *event)
{
    (void)event;
    touch();
}

static void show_saver(void)
{
    if (!saver_overlay) {
        saver_overlay = lv_obj_create(lv_screen_active());
        lv_obj_set_size(saver_overlay, lv_pct(100), lv_pct(100));
        lv_obj_center(saver_overlay);
        lv_obj_set_scrollable(saver_overlay, false);
        lv_obj_set_style_border_width(saver_overlay, 0, 0);
        lv_obj_set_style_bg_color(saver_overlay, lv_color_black(), 0);
        lv_obj_add_event_cb(saver_overlay, wake_saver, LV_EVENT_CLICKED, NULL);
        const lv_image_dsc_t *picture = saver_image();
        if (picture) {
            // The phone sends the panel's own size; anything else sits centred on black.
            lv_obj_set_style_pad_all(saver_overlay, 0, 0);
            lv_obj_t *image = lv_image_create(saver_overlay);
            lv_image_set_src(image, picture);
            lv_obj_center(image);
        } else {
            lv_obj_t *label = lv_label_create(saver_overlay);
            lv_label_set_text(label, settings.saver);
            lv_obj_set_style_text_color(label, lv_color_white(), 0);
            lv_obj_center(label);
        }
    }
    lv_obj_set_hidden(saver_overlay, false);
}

static void reset_screen(void)
{
    status = NULL;
    list = NULL;
    saver_overlay = NULL;
    memset(cards, 0, sizeof(cards));
    lv_obj_clean(lv_screen_active());
    touch();
}

static void show_home(void)
{
    reset_screen();
    lv_obj_t *screen = lv_screen_active();
    lv_obj_t *title = caption(screen, "元火摄影箱", INK);
    lv_obj_set_style_text_font(title, &ui_title_font, 0);
    lv_obj_align(title, LV_ALIGN_TOP_LEFT, 17, 17);
    lv_obj_align(caption(screen, phone_mode ? "手机转发" : "板端直控", MUTED), LV_ALIGN_TOP_LEFT, 18, 57);
    lv_obj_t *scan = button(screen, phone_mode ? LV_SYMBOL_REFRESH : "+", request_scan, NULL);
    lv_obj_set_size(scan, 46, 46);
    lv_obj_set_style_pad_all(scan, 0, 0);
    lv_obj_set_style_bg_color(scan, lv_color_hex(ACCENT), 0);
    lv_obj_set_style_text_color(scan, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_text_font(scan, phone_mode ? &lv_font_montserrat_18 : &lv_font_montserrat_24, 0);
    lv_obj_align(scan, LV_ALIGN_TOP_RIGHT, -17, 18);
    lv_obj_align(caption(screen, "设备", ACCENT), LV_ALIGN_TOP_LEFT, 19, 99);
    lv_obj_t *underline = lv_obj_create(screen);
    lv_obj_set_size(underline, 23, 3);
    lv_obj_set_style_radius(underline, LV_RADIUS_CIRCLE, 0);
    lv_obj_set_style_border_width(underline, 0, 0);
    lv_obj_set_style_bg_color(underline, lv_color_hex(ACCENT), 0);
    lv_obj_align(underline, LV_ALIGN_TOP_LEFT, 23, 121);
    lv_obj_t *controls = lv_obj_create(screen);
    lv_obj_set_size(controls, 205, 44);
    lv_obj_align(controls, LV_ALIGN_TOP_RIGHT, -14, 88);
    lv_obj_set_style_pad_all(controls, 0, 0);
    lv_obj_set_style_bg_opa(controls, LV_OPA_TRANSP, 0);
    lv_obj_set_style_border_width(controls, 0, 0);
    lv_obj_set_scrollable(controls, false);
    lv_obj_set_flex_flow(controls, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(controls, LV_FLEX_ALIGN_SPACE_EVENLY, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_t *on = button(controls, "全部开", global_control, (void *)1);
    lv_obj_set_style_bg_color(on, lv_color_hex(ACCENT_SOFT), 0);
    lv_obj_set_style_text_color(on, lv_color_hex(ACCENT), 0);
    button(controls, "全部关", global_control, NULL);
    status = caption(screen, message, MUTED);
    lv_obj_set_width(status, 328);
    lv_label_set_long_mode(status, LV_LABEL_LONG_DOT);
    lv_obj_align(status, LV_ALIGN_TOP_MID, 0, 135);

    list = lv_obj_create(screen);
    lv_obj_set_size(list, 344, 232);
    lv_obj_align(list, LV_ALIGN_TOP_MID, 0, 162);
    lv_obj_set_style_bg_opa(list, LV_OPA_TRANSP, 0);
    lv_obj_set_style_border_width(list, 0, 0);
    lv_obj_set_style_pad_all(list, 0, 0);
    lv_obj_set_style_pad_row(list, 8, 0);
    lv_obj_set_flex_flow(list, LV_FLEX_FLOW_COLUMN);
    for (size_t i = 0; i < lamp_count; i++) {
        if (in_scope(lamps[i].light.link, scope)) {
            make_card(i);
        }
    }
    navigation(screen, false);
}

static bool add_light(const Light *light)
{
    if (!light_valid(light) || lamp_count == LIGHT_LIMIT) {
        return false;
    }
    for (size_t i = 0; i < lamp_count; i++) {
        const Light *old = &lamps[i].light;
        if (old->link == light->link && old->group == light->group &&
            old->address_type == light->address_type &&
            !memcmp(old->address, light->address, sizeof(light->address))) {
            return false;
        }
    }
    lamps[lamp_count++].light = *light;
    edited();
    return true;
}

static void add_broadcast(lv_event_t *event)
{
    touch();
    if (shutting_down || phone_mode) {
        return;
    }
    const char *text = lv_textarea_get_text(add_text);
    uintptr_t kind = (uintptr_t)lv_event_get_user_data(event);
    Light light = {.brightness = 50, .kelvin = 5600};
    unsigned first, second, third, group;
    char trailing;

    if (kind == 2) {
        if (sscanf(text, "%u %u %c", &first, &group, &trailing) != 2 ||
            first < 1 || first > 100 || group < 1 || group > 6) {
            note("请输入 MODE2 频道与分组编号。");
            return;
        }
        light.link = LYD;
        light.address[0] = first;
        light.group = group - 1;
        snprintf(light.name, sizeof(light.name), "Mi150 CH%u %c", first, 'A' + light.group);
    } else {
        if (strlen(text) < 8 || text[6] != ' ' ||
            strspn(text, "0123456789abcdefABCDEF") != 6 ||
            sscanf(text, "%2x%2x%2x %u %c", &first, &second, &third, &group, &trailing) != 4 ||
            group < 1 || group > 8) {
            note("请输入六位地址，分组为 1 至 8。");
            return;
        }
        light.link = GC;
        light.address[0] = first;
        light.address[1] = second;
        light.address[2] = third;
        light.group = group;
        light.color_capable = kind == 1;
        snprintf(light.name, sizeof(light.name), "%s %02X%02X%02X",
                 light.color_capable ? "GCA30C" : "GC", first, second, third);
    }
    if (add_light(&light)) {
        lv_textarea_set_text(add_text, "");
        note("灯具已添加，可返回灯光控制。");
    } else {
        note("地址无效、灯具重复或列表已满。");
    }
}

static void close_settings(lv_event_t *event)
{
    (void)event;
    if (!shutting_down) {
        show_home();
    }
}

static void setting_change(lv_event_t *event)
{
    touch();
    lv_obj_t *target = lv_event_get_target(event);
    switch ((uintptr_t)lv_event_get_user_data(event)) {
    case 0:
        scope = lv_dropdown_get_selected(target);
        for (size_t i = 0; i < lamp_count; i++) {
            if (!in_scope(lamps[i].light.link, scope)) {
                lamps[i].resume = false;
            }
        }
        break;
    case 1: {
        const uint8_t minutes[] = {0, 1, 5, 15, 30};
        settings.idle_minutes = minutes[lv_dropdown_get_selected(target)];
        if (!imu_ready && settings.idle_minutes) {
            note("体感传感器不可用。");
        }
        break;
    }
    case 2:
        settings.restore = lv_obj_has_state(target, LV_STATE_CHECKED);
        break;
    case 3:
        snprintf(settings.saver, sizeof(settings.saver), "%s", lv_textarea_get_text(target));
        break;
    case 4:
        requested_phone_mode = lv_dropdown_get_selected(target) == 1;
        return;
    }
    edited();
}

static void request_camera(lv_event_t *event)
{
    touch();
    if (!shutting_down && !camera_job) {
        camera_job = (uintptr_t)lv_event_get_user_data(event);
        note("正在连接或操作 Nikon Zf…");
    }
}

static void request_shutdown(lv_event_t *event)
{
    (void)event;
    touch();
    if (phone_mode && !phone_list_received) {
        note("请先重新连接手机，再关机。");
        return;
    }
    if (!shutting_down) {
        shutting_down = true;
        for (size_t i = 0; i < lamp_count; i++) {
            set_power(&lamps[i], false);
            pending[i] = 0;
            queue_power(i);
        }
        note("正在关闭灯具…");
    }
}

static void keyboard_event(lv_event_t *event)
{
    lv_event_code_t code = lv_event_get_code(event);
    lv_obj_t *keyboard = lv_event_get_user_data(event);
    if (code == LV_EVENT_FOCUSED) {
        lv_obj_t *field = lv_event_get_target(event);
        lv_obj_t *form = lv_obj_get_parent(field);
        lv_keyboard_set_textarea(keyboard, field);
        lv_obj_set_hidden(keyboard, false);
        lv_obj_set_height(form, 166);
        lv_obj_update_layout(form);
        lv_obj_scroll_to_view(field, LV_ANIM_OFF);
    } else {
        lv_obj_t *field = lv_keyboard_get_textarea(keyboard);
        lv_keyboard_set_textarea(keyboard, NULL);
        lv_obj_set_hidden(keyboard, true);
        if (field) {
            lv_obj_set_height(lv_obj_get_parent(field), FORM_HEIGHT);
        }
    }
}

static lv_obj_t *dropdown(lv_obj_t *parent, const char *choices, unsigned value, uintptr_t key)
{
    lv_obj_t *object = lv_dropdown_create(parent);
    lv_obj_set_width(object, lv_pct(100));
    lv_obj_set_style_radius(object, 12, 0);
    lv_obj_set_style_border_width(object, 0, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(TRACK), 0);
    lv_dropdown_set_options(object, choices);
    lv_dropdown_set_selected(object, value);
    lv_obj_add_event_cb(object, setting_change, LV_EVENT_VALUE_CHANGED, (void *)key);
    return object;
}

static void show_settings(lv_event_t *event)
{
    (void)event;
    reset_screen();
    lv_obj_t *screen = lv_screen_active();
    lv_obj_t *title = caption(screen, "我的", INK);
    lv_obj_set_style_text_font(title, &ui_title_font, 0);
    lv_obj_align(title, LV_ALIGN_TOP_LEFT, 17, 13);
    lv_obj_t *off = button(screen, LV_SYMBOL_POWER "  关机", request_shutdown, NULL);
    lv_obj_set_style_text_color(off, lv_color_hex(ACCENT), 0);
    lv_obj_align(off, LV_ALIGN_TOP_RIGHT, -17, 12);
    status = caption(screen, message, MUTED);
    lv_obj_set_width(status, 328);
    lv_label_set_long_mode(status, LV_LABEL_LONG_DOT);
    lv_obj_align(status, LV_ALIGN_TOP_MID, 0, 54);

    lv_obj_t *form = lv_obj_create(screen);
    lv_obj_set_size(form, 344, FORM_HEIGHT);
    lv_obj_align(form, LV_ALIGN_TOP_MID, 0, 76);
    lv_obj_set_flex_flow(form, LV_FLEX_FLOW_COLUMN);
    lv_obj_set_style_bg_color(form, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_border_width(form, 0, 0);
    lv_obj_set_style_radius(form, 22, 0);
    lv_obj_set_style_pad_row(form, 9, 0);

    caption(form, "连接设置", ACCENT);
    dropdown(form, "板端直控\n手机转发", phone_mode, 4);
    dropdown(form, phone_mode ? "全部品牌\n仅影器\n仅轻装时代" : "双品牌\n仅影器\n仅轻装时代", scope, 0);
    caption(form, "使用偏好", ACCENT);
    uint8_t minutes = settings.idle_minutes;
    dropdown(form, "体感关灯已关闭\n静止 1 分钟关灯\n静止 5 分钟关灯\n静止 15 分钟关灯\n静止 30 分钟关灯",
             minutes >= 30 ? 4 : minutes >= 15 ? 3 : minutes >= 5 ? 2 : minutes ? 1 : 0, 1);
    lv_obj_t *restore = lv_checkbox_create(form);
    lv_checkbox_set_text(restore, "开机恢复灯光参数");
    if (settings.restore) {
        lv_obj_add_state(restore, LV_STATE_CHECKED);
    }
    lv_obj_add_event_cb(restore, setting_change, LV_EVENT_VALUE_CHANGED, (void *)2);
    caption(form, "屏保文字", MUTED);
    saver_text = lv_textarea_create(form);
    lv_obj_set_width(saver_text, lv_pct(100));
    lv_textarea_set_one_line(saver_text, true);
    lv_textarea_set_max_length(saver_text, sizeof(settings.saver) - 1);
    lv_textarea_set_placeholder_text(saver_text, "屏保文字");
    lv_textarea_set_text(saver_text, settings.saver);
    lv_obj_add_event_cb(saver_text, setting_change, LV_EVENT_VALUE_CHANGED, (void *)3);
    caption(form, "添加广播灯", ACCENT);
    caption(form, "GC: 1A2B3C 2 | MODE2: 12 1 (A)", MUTED);
    add_text = lv_textarea_create(form);
    lv_obj_set_width(add_text, lv_pct(100));
    lv_textarea_set_one_line(add_text, true);
    lv_textarea_set_max_length(add_text, 12);
    lv_textarea_set_accepted_chars(add_text, "0123456789ABCDEFabcdef ");
    lv_textarea_set_placeholder_text(add_text, "地址或频道，加分组");
    button(form, "添加影器白光灯", add_broadcast, NULL);
    button(form, "添加 GCA30C", add_broadcast, (void *)1);
    button(form, "添加 Mi150 MODE2", add_broadcast, (void *)2);
    caption(form, "尼康相机", ACCENT);
    button(form, "配对 Nikon Zf", request_camera, (void *)1);
    button(form, "重新连接相机", request_camera, (void *)2);
    button(form, "拍照", request_camera, (void *)3);
    button(form, "开始或停止录像", request_camera, (void *)4);

    navigation(screen, true);
    lv_obj_t *keyboard = lv_keyboard_create(screen);
    lv_obj_set_height(keyboard, 176);
    lv_obj_set_hidden(keyboard, true);
    lv_obj_add_event_cb(add_text, keyboard_event, LV_EVENT_FOCUSED, keyboard);
    lv_obj_add_event_cb(saver_text, keyboard_event, LV_EVENT_FOCUSED, keyboard);
    lv_obj_add_event_cb(keyboard, keyboard_event, LV_EVENT_READY, keyboard);
    lv_obj_add_event_cb(keyboard, keyboard_event, LV_EVENT_CANCEL, keyboard);
}

static void init_motion_and_power(void)
{
    i2c_master_bus_handle_t bus;
    if (i2c_master_get_bus_handle(I2C_NUM_0, &bus) != ESP_OK) {
        return;
    }
    const i2c_device_config_t config = {
        .dev_addr_length = I2C_ADDR_BIT_LEN_7, .device_address = 0x34, .scl_speed_hz = 400000
    };
    if (i2c_master_probe(bus, config.device_address, 25) == ESP_OK) {
        i2c_master_bus_add_device(bus, &config, &pmu);
    }
    const uint8_t addresses[] = {QMI8658_ADDRESS_HIGH, QMI8658_ADDRESS_LOW};
    for (size_t i = 0; i < sizeof(addresses); i++) {
        if (i2c_master_probe(bus, addresses[i], 25) == ESP_OK) {
            imu_ready = qmi8658_init(&imu, bus, addresses[i]) == ESP_OK &&
                        qmi8658_write_register(&imu, QMI8658_CTRL1, 0x60) == ESP_OK &&
                        qmi8658_set_accel_range(&imu, QMI8658_ACCEL_RANGE_4G) == ESP_OK &&
                        qmi8658_set_accel_odr(&imu, QMI8658_ACCEL_ODR_250HZ) == ESP_OK &&
                        qmi8658_set_gyro_range(&imu, QMI8658_GYRO_RANGE_256DPS) == ESP_OK &&
                        qmi8658_set_gyro_odr(&imu, QMI8658_GYRO_ODR_250HZ) == ESP_OK &&
                        qmi8658_enable_sensors(&imu, QMI8658_ENABLE_ACCEL | QMI8658_ENABLE_GYRO) == ESP_OK;
            qmi8658_set_accel_unit_mps2(&imu, true);
            qmi8658_set_gyro_unit_dps(&imu, true);
            break;
        }
    }
}

static bool power_down(void)
{
    uint8_t reg = 0x10, old;
    if (!pmu || i2c_master_transmit_receive(pmu, &reg, 1, &old, 1, 50) != ESP_OK) {
        return false;
    }
    const uint8_t command[] = {reg, old | 1};
    return i2c_master_transmit(pmu, command, sizeof(command), 50) == ESP_OK;
}

static void motion_and_saver(void)
{
    // shortcut: initial motion thresholds, calibrate with the board hot-shoe mounted.
    static int64_t last_sample;
    static bool previous_valid;
    static float previous[3];
    const int64_t now = esp_timer_get_time();
    if (now - last_sample >= 100000) {
        last_sample = now;
        qmi8658_data_t data;
        if (imu_ready && qmi8658_read_sensor_data(&imu, &data) == ESP_OK) {
            const float delta = fabsf(data.accelX - previous[0]) +
                                fabsf(data.accelY - previous[1]) +
                                fabsf(data.accelZ - previous[2]);
            const float rotation = fabsf(data.gyroX) + fabsf(data.gyroY) + fabsf(data.gyroZ);
            previous[0] = data.accelX;
            previous[1] = data.accelY;
            previous[2] = data.accelZ;
            if (previous_valid && (delta > 0.75f || rotation > 9.0f)) {
                touch();
                if (asleep) {
                    asleep = false;
                    for (size_t i = 0; i < lamp_count; i++) {
                        if (in_scope(lamps[i].light.link, scope) && resume_lamp(&lamps[i])) {
                            queue_power(i);
                            card_update(i);
                        }
                    }
                }
            }
            previous_valid = true;
        } else {
            previous_valid = false;
        }
    }
    if (previous_valid && !asleep && settings.idle_minutes &&
        now - activity_us > (int64_t)settings.idle_minutes * 60 * 1000000) {
        asleep = true;
        for (size_t i = 0; i < lamp_count; i++) {
            if (in_scope(lamps[i].light.link, scope) && lamps[i].on) {
                suspend_lamp(&lamps[i]);
                queue_power(i);
                card_update(i);
            }
        }
    }
    if (now - activity_us > (int64_t)SAVER_SECONDS * 1000000) {
        show_saver();
    }
}

static void run_scan(void)
{
    Light results[LIGHT_LIMIT];
    const int found = radio_scan(results, LIGHT_LIMIT);
    int connected = 0;
    bool accepted[LIGHT_LIMIT] = {0};
    for (int i = 0; i < found; i++) {
        accepted[i] = radio_connect(&results[i]);
        connected += accepted[i];
    }
    bsp_display_lock(0);
    for (int i = 0; i < found; i++) {
        if (accepted[i]) {
            add_light(&results[i]);
        }
    }
    char text[MAX_STATUS];
    if (found < 0) {
        note("扫描失败，点右上角重试。");
    } else {
        snprintf(text, sizeof(text), "MODE1 已连接 %d/%d 台", connected, found);
        note(text);
    }
    scan_requested = false;
    if (list) {
        show_home();
    }
    bsp_display_unlock();
}

static uint16_t le16(const uint8_t *bytes)
{
    return bytes[0] | (uint16_t)bytes[1] << 8;
}

static uint32_t le32(const uint8_t *bytes)
{
    return le16(bytes) | (uint32_t)le16(bytes + 2) << 16;
}

static void read_phone_message(const RelayMessage *message)
{
    const uint8_t *data = message->data;
    if (message->type == 3 && message->size >= 1 && data[0] <= LIGHT_LIMIT) {
        size_t cursor = 1;
        for (size_t i = 0; i < data[0]; i++) {
            if (cursor + 8 > message->size || cursor + 8 + data[cursor + 7] > message->size) {
                return;
            }
            cursor += 8 + data[cursor + 7];
        }
        if (cursor != message->size) {
            return;
        }
        phone_list_received = true;
        lamp_count = data[0];
        cursor = 1;
        memset(lamps, 0, sizeof(lamps));
        memset(pending, 0, sizeof(pending));
        memset(failure, 0, sizeof(failure));
        for (size_t i = 0; i < lamp_count; i++) {
            Light *light = &lamps[i].light;
            light->address[0] = data[cursor];
            light->address[1] = data[cursor + 1];
            relay_caps[i] = data[cursor + 2];
            relay_min[i] = le16(data + cursor + 3);
            relay_max[i] = le16(data + cursor + 5);
            if (relay_min[i] > relay_max[i] || relay_max[i] > 20000) {
                relay_caps[i] &= ~2u;
                relay_min[i] = relay_max[i] = 5600;
            }
            unsigned len = data[cursor + 7];
            const uint8_t *label = data + cursor + 8;
            light->link = len >= 2 && label[0] == 'G' && label[1] == ' ' ? GC :
                          len >= 2 && label[0] == 'L' && label[1] == ' ' ? LTF : PHONE_OTHER;
            light->brightness = 50;
            light->kelvin = (relay_min[i] + relay_max[i]) / 2;
            light->color_capable = (relay_caps[i] & 8u) != 0;
            for (size_t j = 0; j < len && j < sizeof(light->name) - 1; j++) {
                light->name[j] = label[j] >= 32 && label[j] <= 126 ? label[j] : '?';
            }
            cursor += 8 + len;
        }
        note("手机转发已连接。");
        if (list) {
            show_home();
        }
    } else if (message->type == 4 && message->size == 13) {
        for (size_t i = 0; i < lamp_count; i++) {
            Lamp *lamp = &lamps[i];
            if (memcmp(data, lamp->light.address, 2) || pending[i] || lamp->resume || cards[i].dragging) {
                continue;
            }
            if (data[3] <= 1) {
                lamp->on = data[3] == 1;
            }
            uint16_t brightness = le16(data + 4), kelvin = le16(data + 6), hue = le16(data + 8);
            if (brightness >= 10 && brightness <= 1000) {
                lamp->light.brightness = brightness / 10;
            }
            if (kelvin >= relay_min[i] && kelvin <= relay_max[i]) {
                lamp->light.kelvin = kelvin;
            }
            if (hue <= 359) {
                lamp->light.hue = hue;
            }
            if (data[11] <= 1) {
                lamp->light.color = data[11] == 1 && lamp->light.color_capable;
            }
            card_update(i);
            break;
        }
    } else if (message->type == 7 && message->size == 12) {
        uint32_t lat_bits = le16(data) | (uint32_t)le16(data + 2) << 16;
        uint32_t lon_bits = le16(data + 4) | (uint32_t)le16(data + 6) << 16;
        int32_t lat, lon;
        memcpy(&lat, &lat_bits, sizeof(lat));
        memcpy(&lon, &lon_bits, sizeof(lon));
        if (lat >= -900000000 && lat <= 900000000 && lon >= -1800000000 && lon <= 1800000000) {
            char text[MAX_STATUS];
            snprintf(text, sizeof(text), "GPS %.6f, %.6f", lat / 1e7, lon / 1e7);
            note(text);
        }
    } else if (message->type == 8 && message->size >= 8) {
        uint32_t total = le32(data), offset = le32(data + 4);
        size_t size = message->size - 8u;
        uint8_t status = saver_receive(total, offset, data + 8, size);
        if (status == 0 && offset + size >= total && saver_overlay) {
            // Rebuilt with the new picture (or the text) the next time the screensaver shows.
            lv_obj_delete(saver_overlay);
            saver_overlay = NULL;
        }
        if (status == 0 && offset + size >= total) {
            note(total ? "屏保图片已更新。" : "已恢复文字屏保。");
        }
        const uint8_t ack[] = {message->seq, status};
        relay_send(6, ++relay_seq, ack, sizeof(ack));
    }
}

static void poll_relay(void)
{
    bool connected = relay_connected();
    uint32_t passkey;
    if (relay_passkey(&passkey)) {
        char text[MAX_STATUS];
        snprintf(text, sizeof(text), "请在手机输入配对码 %06lu", (unsigned long)passkey);
        if (strcmp(message, text)) {
            touch();
            note(text);
        }
    }
    if (connected && (!phone_ready || scan_requested)) {
        if (scan_requested) {
            scan_requested = false;
        }
        const uint8_t hello[] = {1, 7, 'C', 'o', 'n', 's', 'o', 'l', 'e'};
        phone_ready = relay_send(1, ++relay_seq, hello, sizeof(hello)) &&
                      relay_send(2, ++relay_seq, NULL, 0);
    } else if (!connected && phone_ready) {
        phone_ready = false;
        phone_list_received = false;
        lamp_count = 0;
        memset(pending, 0, sizeof(pending));
        note("手机已断开，请在 App 中重新连接。");
        if (list) {
            show_home();
        }
    }
    RelayMessage message;
    while (connected && relay_receive(&message, 0)) {
        read_phone_message(&message);
    }
}

static bool send_relay_change(const Lamp *lamp, Change change)
{
    uint8_t data[11] = {lamp->light.address[0], lamp->light.address[1]};
    unsigned brightness = lamp->light.brightness * 10;
    switch (change) {
    case POWER:
        data[2] = 1;
        data[3] = lamp->on;
        break;
    case BRIGHTNESS:
        data[2] = 2;
        data[4] = brightness;
        data[5] = brightness >> 8;
        break;
    case TEMPERATURE:
        data[2] = 4;
        data[6] = lamp->light.kelvin;
        data[7] = lamp->light.kelvin >> 8;
        break;
    case COLOR:
        data[2] = 24;
        data[8] = lamp->light.hue;
        data[9] = lamp->light.hue >> 8;
        data[10] = 100;
        break;
    default:
        return false;
    }
    // v1 has a fixed 12-byte payload. The final effect byte is unused here.
    uint8_t command[12] = {0};
    memcpy(command, data, sizeof(data));
    uint8_t sequence = ++relay_seq;
    if (!relay_send(5, sequence, command, sizeof(command))) {
        return false;
    }
    int64_t deadline = esp_timer_get_time() + 4000000;
    RelayMessage reply;
    while (esp_timer_get_time() < deadline && relay_connected()) {
        if (relay_receive(&reply, 100) && reply.type == 6 && reply.size == 2 && reply.data[0] == sequence) {
            return reply.data[1] == 0;
        }
    }
    return false;
}

static void switch_route(void)
{
    if (requested_phone_mode) {
        radio_release_lights();
    }
    if (requested_phone_mode && !relay_set_active(true)) {
        requested_phone_mode = false;
        note("无法开启手机转发，请重试。");
        return;
    }
    if (requested_phone_mode) {
        memcpy(direct_lamps, lamps, sizeof(lamps));
        direct_count = lamp_count;
        lamp_count = 0;
        note("打开 App 的「我的」连接小灯控台。");
    } else {
        relay_set_active(false);
        memcpy(lamps, direct_lamps, sizeof(lamps));
        lamp_count = direct_count;
        note("已切换到板端直控。");
    }
    phone_mode = requested_phone_mode;
    phone_ready = false;
    phone_list_received = false;
    scan_requested = false;
    asleep = false;
    memset(failure, 0, sizeof(failure));
    show_home();
}

static bool do_one_change(void)
{
    size_t index = 0;
    unsigned mask = 0;
    while (index < lamp_count) {
        mask = pending[index];
        if (mask) {
            break;
        }
        index++;
    }
    if (!mask) {
        return false;
    }
    Change change = (mask & (1u << POWER)) ? POWER :
                    (mask & (1u << BIND)) ? BIND :
                    (mask & (1u << TEMPERATURE)) ? TEMPERATURE : __builtin_ctz(mask);
    unsigned dispatched = 1u << change;
    Lamp lamp = lamps[index];
    if (!phone_mode && lamp.light.link != GC && change != BIND) {
        dispatched = mask;
        change = STATE;
    }
    pending[index] &= ~dispatched;
    uint32_t sent_revision = revision[index];
    const int64_t start = esp_timer_get_time();
    bsp_display_unlock();
    bool ok = phone_mode ? send_relay_change(&lamp, change) : radio_send(&lamp, change);
    ESP_LOGI("console", "%s index=%u change=%d start=%lld end=%lld result=%d",
             phone_mode ? "relay" : "direct", (unsigned)index, change,
             (long long)start, (long long)esp_timer_get_time(), ok);
    bsp_display_lock(0);
    if (!ok && sent_revision == revision[index]) {
        failure[index] = true;
        pending[index] = 0;
        note("发送失败，请重试。");
    }
    if (!cards[index].dragging) {
        card_update(index);
    }
    return true;
}

void app_main(void)
{
    // Preserve the settings partition on any NVS initialization error.
    if (nvs_flash_init() == ESP_OK) {
        load_settings();
    }
    saver_load();
    lv_display_t *display = bsp_display_start();
    if (!display) {
        ESP_LOGE("console", "AMOLED initialization failed");
        return;
    }
    bsp_display_brightness_set(70);
    init_motion_and_power();
    const bool bluetooth_started = radio_start();
    bsp_display_lock(0);
    if (!bluetooth_started) {
        note("蓝牙启动失败。");
    }
    lv_display_set_theme(display, lv_theme_default_init(display, lv_color_hex(ACCENT),
                         lv_color_hex(ACCENT), false, &ui_body_font));
    lv_obj_t *screen = lv_screen_active();
    lv_obj_set_style_bg_color(screen, lv_color_hex(0xf8dad6), 0);
    lv_obj_set_style_bg_grad_color(screen, lv_color_hex(0xf8f5f4), 0);
    lv_obj_set_style_bg_grad_dir(screen, LV_GRAD_DIR_VER, 0);
    lv_obj_set_style_bg_main_stop(screen, 0, 0);
    lv_obj_set_style_bg_grad_stop(screen, 230, 0);
    lv_obj_set_style_text_font(screen, &ui_body_font, 0);
    lv_obj_set_style_text_color(screen, lv_color_hex(INK), 0);
    lv_obj_set_scrollable(screen, false);
    show_home();
    bsp_display_unlock();

    while (true) {
        bsp_display_lock(0);
        if (phone_mode && !shutting_down) {
            poll_relay();
        }
        if (!shutting_down) {
            motion_and_saver();
        }
        if (dirty && !shutting_down && esp_timer_get_time() - edited_us > 1500000) {
            dirty = false;
            if (!save_settings()) {
                note("设置保存失败。");
            }
        }
        if (do_one_change()) {
            bsp_display_unlock();
            vTaskDelay(pdMS_TO_TICKS(10));
            continue;
        }
        if (!shutting_down && requested_phone_mode != phone_mode) {
            switch_route();
        }
        if (shutting_down) {
            bool ok = true;
            for (size_t i = 0; i < lamp_count; i++) {
                ok &= !failure[i];
            }
            if (ok && save_settings() && power_down()) {
                bsp_display_unlock();
                vTaskDelay(pdMS_TO_TICKS(1000));
                bsp_display_lock(0);
            }
            note("关机未完成，请检查灯具后重试。");
            shutting_down = false;
        }
        bool scan = scan_requested && !phone_mode;
        uintptr_t camera = camera_job;
        bsp_display_unlock();
        if (camera) {
            bool ok = camera <= 2 ? radio_camera_connect(camera == 1) : radio_camera_trigger(camera == 4);
            bsp_display_lock(0);
            camera_job = 0;
            note(ok ? (camera <= 2 ? "尼康相机已连接。" : "已发送相机指令。") :
                 "相机指令失败，请检查遥控模式。");
            bsp_display_unlock();
        } else if (scan) {
            run_scan();
        }
        vTaskDelay(pdMS_TO_TICKS(25));
    }
}
