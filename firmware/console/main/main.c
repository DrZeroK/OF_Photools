#include "console.h"
#include "radio.h"
#include "relay.h"
#include "saver.h"
#include "ui_assets.h"
#include "bsp/esp-bsp.h"
#include "driver/gpio.h"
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
#include <time.h>

enum { BRIGHTNESS_MIN = 1, MAX_STATUS = 160, LINK_SECONDS = 180 };
enum { DISPLAY_MIN = 10, DISPLAY_DEFAULT = 50, DISPLAY_MAX = 100 };
enum {
    ACCENT = 0xff7377, ACCENT_FILL = 0x9e292d, ACCENT_SOFT = 0x42171c, INK = 0xeeeeef,
    MUTED = 0xa7a7b0, SURFACE = 0x111114, TRACK = 0x222226, SWITCH_OFF = 0x36363c,
    SCREEN_W = 368, SCREEN_H = 448, SCREEN_RADIUS = 58, BACKGROUND = 0x000000,
    HEADER = 64, NAV_HEIGHT = 58, NAV_INSET = 12, EDGE = 8,
    PANEL_RADIUS = SCREEN_RADIUS - EDGE, PANEL_PAD = 12,
    CALIBRATION_RADIUS_MAX = 100,
    LIST_W = SCREEN_W - 2 * EDGE, CONTENT_H = SCREEN_H - HEADER - NAV_HEIGHT - NAV_INSET - EDGE,
    FORM_HEIGHT = CONTENT_H, CARD_H = 112,
};

typedef enum { DIRECT, RELAY, SYNCED } Route;
// LINK_CLOSING keeps the link up briefly so the final Ack reaches the phone before it closes.
typedef enum { LINK_NONE, LINK_SYNC, LINK_IMAGE, LINK_CLOSING } LinkJob;

// Version 1 layout, read once to migrate settings saved by the previous firmware.
typedef struct {
    char name[28];
    Link link;
    uint8_t address[6];
    uint8_t address_type;
    uint8_t group;
    bool color_capable;
    bool color;
    uint8_t brightness;
    uint16_t kelvin;
    uint16_t hue;
} LightV1;

typedef struct {
    uint8_t version, count, scope, idle_minutes, restore;
    char saver[32];
    LightV1 lights[LIGHT_LIMIT];
} SettingsV1;

typedef struct {
    uint8_t version, count, scope, idle_minutes, restore, route, saver_image, synced_count;
    uint16_t saver_seconds;
    char saver[32];
    Light lights[LIGHT_LIMIT];
    Light synced[LIGHT_LIMIT];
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

static const uint16_t saver_choices[] = {15, 30, 60, 120, 300, 600, 0};
static Settings settings = {.version = 2, .restore = 1, .saver = "LightHub", .saver_seconds = 30};
static uint8_t display_brightness = DISPLAY_DEFAULT;
static Lamp lamps[LIGHT_LIMIT];
static Lamp kept[2][LIGHT_LIMIT]; // DIRECT and SYNCED lists while the other route is on screen
static size_t kept_count[2];
static uint8_t pending[LIGHT_LIMIT];
// Relay lamps: settings changed while off, sent along with the next power-on.
static uint8_t off_edits[LIGHT_LIMIT];
// Relay sequence a lamp's last command timed out on; a later Ack for it clears the failure.
static uint8_t late_seq[LIGHT_LIMIT], timed_out_seq;
static int8_t failure[LIGHT_LIMIT];
static Card cards[LIGHT_LIMIT];
static size_t lamp_count;
static nvs_handle_t store;
static bool can_save, dirty, scan_requested, shutting_down, asleep, imu_ready;
static Scope scope;
static uintptr_t camera_job;
static Route route, requested_route;
static bool phone_mode, phone_ready, phone_list_received;
static LinkJob link_job;
static int64_t link_deadline;
static Light incoming[LIGHT_LIMIT];
static MeshNode incoming_nodes[LIGHT_LIMIT];
static MeshNetwork incoming_network;
static bool incoming_mesh;
static size_t incoming_count;
static unsigned incoming_skipped;
static uint32_t image_size, image_received;
static uint8_t relay_seq;
static uint8_t relay_caps[LIGHT_LIMIT];
static lv_obj_t *status, *list, *saver_overlay, *camera_box;
// Broadcast light picker: kind dropdown, six hex digit rollers, channel and group rollers.
static lv_obj_t *add_kind, *hex_row, *hex_digits[6], *channel_roller, *group_roller;
static lv_obj_t *rec_label, *rec_ring;
static lv_obj_t *corner_ring;
static int32_t calibration_radius = SCREEN_RADIUS;
static bool camera_connected, recording;
static int64_t rec_started;
static uint32_t revision[LIGHT_LIMIT];
static int64_t activity_us, edited_us;
static qmi8658_dev_t imu;
static char message[MAX_STATUS] = "点右上角 + 扫描直连灯，或在「我的」添加广播灯。";
static i2c_master_dev_handle_t pmu, rtc;
static lv_obj_t *center_time, *center_date, *center_battery, *center_phone;
static int64_t center_updated_us;
static bool settings_page;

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

static uint16_t clamp16(unsigned value, unsigned low, unsigned high)
{
    return value < low ? low : value > high ? high : value;
}

static void restore_light(Light *light)
{
    if (!settings.restore) {
        light->brightness = 50;
        light->kelvin = clamp16(5600, light->min_kelvin, light->max_kelvin);
        light->hue = 0;
        light->color = false;
    }
}

static Light migrate_light(const LightV1 *old)
{
    Light light = {.link = old->link, .address_type = old->address_type, .group = old->group,
                   .color_capable = old->color_capable, .color = old->color, .brightness = old->brightness,
                   .kelvin = old->kelvin, .hue = old->hue, .min_kelvin = 2700, .max_kelvin = 6500};
    memcpy(light.name, old->name, sizeof(old->name));
    light.name[sizeof(old->name) - 1] = '\0';
    memcpy(light.address, old->address, sizeof(light.address));
    return light;
}

static bool read_settings(Settings *saved)
{
    size_t size = 0;
    if (nvs_get_blob(store, "settings", NULL, &size) != ESP_OK) {
        return false;
    }
    if (size == sizeof(Settings)) {
        return nvs_get_blob(store, "settings", saved, &size) == ESP_OK && saved->version == 2;
    }
    static SettingsV1 old;
    if (size != sizeof(old) || nvs_get_blob(store, "settings", &old, &size) != ESP_OK || old.version != 1 ||
        old.count > LIGHT_LIMIT) {
        return false;
    }
    *saved = (Settings){.version = 2, .count = old.count, .scope = old.scope, .idle_minutes = old.idle_minutes,
                        .restore = old.restore, .route = DIRECT, .saver_seconds = 30};
    memcpy(saved->saver, old.saver, sizeof(saved->saver));
    for (size_t i = 0; i < old.count; i++) {
        saved->lights[i] = migrate_light(&old.lights[i]);
    }
    return true;
}

static bool lights_valid(const Light *lights, size_t count)
{
    for (size_t i = 0; i < count; i++) {
        if (!light_valid(&lights[i])) {
            return false;
        }
    }
    return true;
}

static void load_settings(void)
{
    if (nvs_open("console", NVS_READWRITE, &store) != ESP_OK) {
        return;
    }
    can_save = true;
    uint8_t brightness;
    if (nvs_get_u8(store, "screen_pct", &brightness) == ESP_OK &&
        brightness >= DISPLAY_MIN && brightness <= DISPLAY_MAX) {
        display_brightness = brightness;
    }
    static Settings saved;
    bool seconds_ok = false;
    if (!read_settings(&saved)) {
        return;
    }
    for (size_t i = 0; i < sizeof(saver_choices) / sizeof(saver_choices[0]); i++) {
        seconds_ok |= saved.saver_seconds == saver_choices[i];
    }
    if (saved.count > LIGHT_LIMIT || saved.synced_count > LIGHT_LIMIT || saved.scope > LTF_ONLY ||
        saved.idle_minutes > 30 || saved.restore > 1 || (saved.route != DIRECT && saved.route != SYNCED) ||
        saved.saver_image > 1 || !seconds_ok || !memchr(saved.saver, '\0', sizeof(saved.saver)) ||
        !lights_valid(saved.lights, saved.count) || !lights_valid(saved.synced, saved.synced_count)) {
        return;
    }
    settings = saved;
    for (size_t i = 0; i < saved.count; i++) {
        lamps[i].light = saved.lights[i];
        restore_light(&lamps[i].light);
    }
    for (size_t i = 0; i < saved.synced_count; i++) {
        kept[1][i].light = saved.synced[i];
        restore_light(&kept[1][i].light);
    }
    lamp_count = saved.count;
    kept_count[1] = saved.synced_count;
    scope = saved.scope;
    requested_route = saved.route;
}

static bool save_settings(void)
{
    const Lamp *direct = route == DIRECT ? lamps : kept[0];
    const Lamp *synced = route == SYNCED ? lamps : kept[1];
    settings.count = route == DIRECT ? lamp_count : kept_count[0];
    settings.synced_count = route == SYNCED ? lamp_count : kept_count[1];
    settings.scope = scope;
    for (size_t i = 0; i < LIGHT_LIMIT; i++) {
        settings.lights[i] = i < settings.count ? direct[i].light : (Light){0};
        settings.synced[i] = i < settings.synced_count ? synced[i].light : (Light){0};
    }
    return can_save && nvs_set_blob(store, "settings", &settings, sizeof(settings)) == ESP_OK &&
           nvs_set_u8(store, "screen_pct", display_brightness) == ESP_OK &&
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
    if (lamps[index].on && phone_mode) {
        for (Change change = 0; change < 8; change++) {
            if (off_edits[index] & (1u << change)) {
                queue_change(index, change);
            }
        }
        off_edits[index] = 0;
    }
    if (lamps[index].on && !phone_mode && lamps[index].light.link == GC) {
        queue_change(index, lamps[index].light.color ? COLOR : TEMPERATURE);
        if (!lamps[index].light.color) {
            queue_change(index, BRIGHTNESS);
        }
    }
}

static void show_home(void);
static void show_settings(lv_event_t *event);
static void close_settings(lv_event_t *event);
static void show_control_center(lv_event_t *event);

static void touch(void)
{
    activity_us = esp_timer_get_time();
    if (saver_overlay && !lv_obj_is_hidden(saver_overlay)) {
        lv_obj_set_hidden(saver_overlay, true);
        if (corner_ring) {
            lv_obj_set_style_radius(lv_screen_active(), 0, 0);
        }
    }
}

static void drop_saver(void)
{
    if (saver_overlay) {
        lv_obj_delete(saver_overlay);
        saver_overlay = NULL;
    }
}

static lv_obj_t *button(lv_obj_t *parent, const char *text, lv_event_cb_t callback, void *data)
{
    lv_obj_t *object = lv_button_create(parent);
    lv_obj_set_height(object, 46);
    lv_obj_set_style_radius(object, LV_RADIUS_CIRCLE, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(TRACK), 0);
    lv_obj_set_style_text_color(object, lv_color_hex(INK), 0);
    lv_obj_set_style_shadow_width(object, 0, 0);
    lv_obj_set_style_pad_hor(object, 14, 0);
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

static lv_obj_t *plain_box(lv_obj_t *parent)
{
    lv_obj_t *box = lv_obj_create(parent);
    lv_obj_set_style_pad_all(box, 0, 0);
    lv_obj_set_style_bg_opa(box, LV_OPA_TRANSP, 0);
    lv_obj_set_style_border_width(box, 0, 0);
    lv_obj_set_scrollable(box, false);
    return box;
}

// One header row replaces the page titles: a scrolling status line on the left, actions on the right.
static lv_obj_t *header(lv_obj_t *screen, lv_coord_t actions_width)
{
    enum { LEFT_INSET = 26, RIGHT_INSET = 14, ACTION_GAP = 8 };
    status = caption(screen, message, MUTED);
    lv_obj_set_width(status, SCREEN_W - LEFT_INSET - RIGHT_INSET - ACTION_GAP - actions_width);
    lv_label_set_long_mode(status, LV_LABEL_LONG_SCROLL_CIRCULAR);
    lv_obj_align(status, LV_ALIGN_TOP_LEFT, LEFT_INSET, 16);
    lv_obj_t *edge = plain_box(screen);
    lv_obj_set_size(edge, SCREEN_W, 11);
    lv_obj_align(edge, LV_ALIGN_TOP_MID, 0, 0);
    lv_obj_set_press_lock(edge, true);
    lv_obj_add_event_cb(edge, show_control_center, LV_EVENT_CLICKED, NULL);
    lv_obj_t *handle = plain_box(edge);
    lv_obj_set_size(handle, 54, 5);
    lv_obj_center(handle);
    lv_obj_set_clickable(handle, false);
    lv_obj_set_style_bg_opa(handle, LV_OPA_COVER, 0);
    lv_obj_set_style_bg_color(handle, lv_color_hex(SWITCH_OFF), 0);
    lv_obj_set_style_radius(handle, LV_RADIUS_CIRCLE, 0);
    lv_obj_t *actions = plain_box(screen);
    lv_obj_set_size(actions, actions_width, 46);
    lv_obj_align(actions, LV_ALIGN_TOP_RIGHT, -RIGHT_INSET, 11);
    lv_obj_set_flex_flow(actions, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(actions, LV_FLEX_ALIGN_END, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_set_style_pad_column(actions, 6, 0);
    return actions;
}

typedef enum { PAGE_HOME, PAGE_SETTINGS } Page;
static void show_camera(lv_event_t *event);

static void navigation(lv_obj_t *parent, Page selected)
{
    lv_obj_t *bar = lv_obj_create(parent);
    // The pill clears both bottom corners of the display.
    lv_obj_set_size(bar, LIST_W, NAV_HEIGHT);
    lv_obj_align(bar, LV_ALIGN_BOTTOM_MID, 0, -NAV_INSET);
    lv_obj_set_scrollable(bar, false);
    lv_obj_set_style_border_width(bar, 0, 0);
    lv_obj_set_style_radius(bar, LV_RADIUS_CIRCLE, 0);
    lv_obj_set_style_bg_color(bar, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_pad_all(bar, 5, 0);
    lv_obj_set_flex_flow(bar, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(bar, LV_FLEX_ALIGN_SPACE_EVENLY, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_t *tabs[] = {
        button(bar, LV_SYMBOL_LIST " 灯光", close_settings, NULL),
        button(bar, LV_SYMBOL_SETTINGS " 我的", show_settings, NULL),
    };
    for (Page page = PAGE_HOME; page <= PAGE_SETTINGS; page++) {
        lv_obj_t *tab = tabs[page];
        lv_obj_set_width(tab, 156);
        lv_obj_set_style_pad_hor(tab, 0, 0);
        lv_obj_set_style_bg_color(tab, lv_color_hex(page == selected ? ACCENT_SOFT : SURFACE), 0);
        lv_obj_set_style_text_color(tab, lv_color_hex(page == selected ? ACCENT : MUTED), 0);
        lv_obj_set_clickable(tab, page != selected);
    }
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
    const bool has_cct = lamp->light.min_kelvin < lamp->light.max_kelvin &&
                         (!phone_mode || (relay_caps[index] & 2u));
    if (card->alternate && !lamp->light.color && !has_cct) {
        card->alternate = false;
    }
    if (card->alternate && lamp->light.color) {
        lv_slider_set_range(card->slider, 0, 359);
        lv_slider_set_value(card->slider, lamp->light.hue, LV_ANIM_OFF);
        lv_label_set_text_fmt(card->value, "色相 %u°", lamp->light.hue);
    } else if (card->alternate) {
        lv_slider_set_range(card->slider, lamp->light.min_kelvin, lamp->light.max_kelvin);
        lv_slider_set_value(card->slider, lamp->light.kelvin, LV_ANIM_OFF);
        lv_label_set_text_fmt(card->value, "%u K", lamp->light.kelvin);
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
    const Link link = lamps[index].light.link;
    if (!shutting_down && (link == GC || link == ELFIN)) {
        touch();
        queue_change(index, BIND);
        note(link == GC ? "正在绑定。请仅让目标影器灯进入配对。" : "正在对码约 10 秒。请先让精灵灯断电再通电。");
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
    } else if (phone_mode) {
        off_edits[index] |= 1u << (light->color ? COLOR : TEMPERATURE);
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
            lv_label_set_text_fmt(card->value, "色相 %d°", value);
        } else {
            lamp->light.kelvin = clamp16((value + 50) / 100 * 100, lamp->light.min_kelvin, lamp->light.max_kelvin);
            change = TEMPERATURE;
            lv_label_set_text_fmt(card->value, "%u K", lamp->light.kelvin);
        }
        if (lamp->on) {
            queue_change(index, change);
        } else if (phone_mode) {
            off_edits[index] |= 1u << change;
        }
        edited();
    }
}

static const char *brand_mark(Link link)
{
    static const char *marks[LINK_COUNT] = {
        [PHONE_OTHER] = LV_SYMBOL_CHARGE, [ELFIN] = "ELF", [SJTY] = "BSC",
        [ULANZI] = "ULZ", [YONGNUO] = "YN", [ZHIYUN] = "ZY", [NANLINK] = "NL", [GODOX] = "GDX",
        [JINBEI] = "JB", [LUMIN] = "LUM", [VILTROX] = "VTX", [SIDUS] = "AMA",
    };
    return link < LINK_COUNT && marks[link] ? marks[link] : LV_SYMBOL_CHARGE;
}

static void make_card(size_t index)
{
    Lamp *lamp = &lamps[index];
    Card *card = &cards[index];
    void *key = (void *)(uintptr_t)index;
    lv_obj_t *object = lv_obj_create(list);
    lv_obj_set_size(object, lv_pct(100), CARD_H);
    lv_obj_set_scrollable(object, false);
    lv_obj_set_style_pad_all(object, PANEL_PAD, 0);
    lv_obj_set_style_radius(object, PANEL_RADIUS, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_border_width(object, 0, 0);

    lv_obj_t *tile = lv_obj_create(object);
    lv_obj_set_size(tile, 68, 40);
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
        lv_obj_t *mark = caption(tile, brand_mark(lamp->light.link), MUTED);
        lv_obj_set_style_text_font(mark, &lv_font_montserrat_18, 0);
        lv_obj_center(mark);
    }

    const char *name_text = lamp->light.name;
    if (phone_mode && (lamp->light.link == GC || lamp->light.link == LTF) &&
        name_text[0] && name_text[1] == ' ') {
        name_text += 2;
    }
    lv_obj_t *name = caption(object, name_text, INK);
    lv_obj_set_width(name, LIST_W - 2 * PANEL_PAD - 78 - (lamp->light.color_capable ? 82 : 0));
    lv_label_set_long_mode(name, LV_LABEL_LONG_DOT);
    lv_obj_align(name, LV_ALIGN_TOP_LEFT, 78, 6);
    lv_obj_add_event_cb(object, card_tap, LV_EVENT_SHORT_CLICKED, key);
    if (!phone_mode && (lamp->light.link == GC || lamp->light.link == ELFIN)) {
        lv_obj_add_event_cb(object, bind_light, LV_EVENT_LONG_PRESSED, key);
    }
    if (lamp->light.color_capable) {
        lv_obj_t *color = button(object, lamp->light.color ? "彩光" : "白光", change_color, key);
        lv_obj_set_size(color, 76, 40);
        lv_obj_set_style_pad_hor(color, 0, 0);
        lv_obj_align(color, LV_ALIGN_TOP_RIGHT, 0, 0);
    }

    card->slider = lv_slider_create(object);
    lv_obj_set_size(card->slider, LIST_W - 2 * PANEL_PAD - 74, 44);
    lv_obj_align(card->slider, LV_ALIGN_BOTTOM_LEFT, 0, 0);
    lv_obj_set_style_radius(card->slider, 12, LV_PART_MAIN);
    lv_obj_set_style_radius(card->slider, 12, LV_PART_INDICATOR);
    lv_obj_set_style_bg_color(card->slider, lv_color_hex(TRACK), LV_PART_MAIN);
    lv_obj_set_style_bg_opa(card->slider, LV_OPA_TRANSP, LV_PART_KNOB);
    lv_obj_set_style_outline_opa(card->slider, LV_OPA_TRANSP, LV_PART_KNOB);
    lv_obj_set_ext_click_area(card->slider, 6);
    card->value = caption(card->slider, "", INK);
    lv_obj_align(card->value, LV_ALIGN_LEFT_MID, 12, 0);
    card->status = caption(card->slider, "", MUTED);
    lv_obj_align(card->status, LV_ALIGN_RIGHT_MID, -10, 0);
    lv_obj_add_event_cb(card->slider, slider_event, LV_EVENT_ALL, key);

    card->power = lv_switch_create(object);
    lv_obj_set_size(card->power, 64, 40);
    lv_obj_align(card->power, LV_ALIGN_BOTTOM_RIGHT, 0, -2);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(SWITCH_OFF), LV_PART_MAIN);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(ACCENT_FILL), LV_PART_INDICATOR | LV_STATE_CHECKED);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(INK), LV_PART_KNOB);
    lv_obj_set_ext_click_area(card->power, 6);
    lv_obj_add_event_cb(card->power, toggle_light, LV_EVENT_VALUE_CHANGED, key);
    card_update(index);
}

static void set_group_power(bool turn_on)
{
    touch();
    if (shutting_down) {
        return;
    }
    if (turn_on) {
        asleep = false;
    }
    for (size_t i = 0; i < lamp_count; i++) {
        if (in_scope(lamps[i].light.link, scope)) {
            set_power(&lamps[i], turn_on);
            queue_power(i);
            card_update(i);
        }
    }
}

static void global_control(lv_event_t *event)
{
    set_group_power(lv_event_get_user_data(event) != NULL);
}

static void poll_boot_button(lv_timer_t *timer)
{
    (void)timer;
    // Require a stable release before accepting the first press after boot.
    static bool sampled_pressed = true, stable_pressed = true;
    static int64_t sampled_us;
    const bool pressed = gpio_get_level(GPIO_NUM_0) == 0;
    const int64_t now = esp_timer_get_time();
    if (pressed != sampled_pressed) {
        sampled_pressed = pressed;
        sampled_us = now;
    }
    if (pressed == stable_pressed || now - sampled_us < 30000) {
        return;
    }
    stable_pressed = pressed;
    if (!pressed || shutting_down) {
        return;
    }

    bool have_lamps = false;
    bool any_on = false;
    for (size_t i = 0; i < lamp_count; i++) {
        if (in_scope(lamps[i].light.link, scope)) {
            have_lamps = true;
            any_on |= lamps[i].on;
        }
    }
    if (have_lamps) {
        set_group_power(!any_on);
    } else {
        touch();
        note("当前范围内没有灯具。");
    }
    ESP_LOGI("console", "BOOT key: %s", !have_lamps ? "empty" : any_on ? "off" : "on");
}

static void start_boot_button(void)
{
    const gpio_config_t input = {
        .pin_bit_mask = 1ULL << GPIO_NUM_0, .mode = GPIO_MODE_INPUT, .pull_up_en = GPIO_PULLUP_ENABLE,
    };
    if (gpio_config(&input) == ESP_OK && lv_timer_create(poll_boot_button, 20, NULL)) {
        ESP_LOGI("console", "BOOT key ready");
    } else {
        ESP_LOGW("console", "BOOT key initialization failed");
    }
}

static void end_link(void)
{
    if (!phone_mode) {
        relay_set_active(false);
        phone_ready = false;
    }
    link_job = LINK_NONE;
    image_size = 0;
}

static void start_link(LinkJob job)
{
    if (shutting_down) {
        return;
    }
    if (phone_mode) {
        link_job = job;
        phone_ready = phone_ready && (job != LINK_SYNC || relay_send(8, ++relay_seq, NULL, 0));
        note(job == LINK_SYNC ? "正在读取手机灯库…" : "请在 App 的「我的」发送屏保图片。");
        return;
    }
    if (!link_job && !relay_set_active(true)) {
        note("无法开启手机连接，请重试。");
        return;
    }
    link_job = job;
    link_deadline = esp_timer_get_time() + (int64_t)LINK_SECONDS * 1000000;
    phone_ready = false;
    note(job == LINK_SYNC ? "等待 App 连接，连接后自动同步" : "等待 App 连接并发送图片");
}

static void request_scan(lv_event_t *event)
{
    (void)event;
    touch();
    if (route == SYNCED) {
        start_link(LINK_SYNC);
    } else if (!scan_requested && !shutting_down) {
        scan_requested = true;
        note(phone_mode ? "正在读取手机灯具列表…" : "正在扫描直连灯…");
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
        lv_obj_set_style_pad_all(saver_overlay, 0, 0);
        lv_obj_set_style_radius(saver_overlay, 0, 0);
        lv_obj_set_style_border_width(saver_overlay, 0, 0);
        lv_obj_set_style_bg_color(saver_overlay, lv_color_black(), 0);
        lv_obj_add_event_cb(saver_overlay, wake_saver, LV_EVENT_CLICKED, NULL);
        const lv_image_dsc_t *picture = settings.saver_image ? saver_picture() : NULL;
        if (picture) {
            lv_obj_center(lv_image_create(saver_overlay));
            lv_image_set_src(lv_obj_get_child(saver_overlay, 0), picture);
        } else {
            lv_obj_t *label = lv_label_create(saver_overlay);
            lv_label_set_text(label, settings.saver);
            lv_obj_set_style_text_color(label, lv_color_hex(MUTED), 0);
            lv_obj_set_style_transform_scale(label, 512, 0);
            lv_obj_center(label);
            lv_obj_update_layout(label);
            lv_obj_set_style_transform_pivot_x(label, lv_obj_get_width(label) / 2, 0);
            lv_obj_set_style_transform_pivot_y(label, lv_obj_get_height(label) / 2, 0);
        }
    }
    if (corner_ring && lv_obj_get_style_radius(lv_screen_active(), 0) == 0) {
        lv_obj_set_style_radius(lv_screen_active(), SCREEN_RADIUS, 0);
    }
    lv_obj_set_hidden(saver_overlay, false);
}

static void reset_screen(void)
{
    if (corner_ring) {
        lv_obj_set_style_radius(lv_screen_active(), SCREEN_RADIUS, 0);
        if (rec_ring) {
            lv_obj_set_hidden(rec_ring, !recording);
        }
    }
    corner_ring = NULL;
    status = NULL;
    list = NULL;
    saver_overlay = NULL;
    camera_box = NULL;
    center_time = NULL;
    rec_label = NULL;
    memset(cards, 0, sizeof(cards));
    lv_obj_clean(lv_screen_active());
    touch();
}

static const char *empty_hint(void)
{
    return route == SYNCED ? "点右上角同步手机灯库" :
           route == RELAY  ? "等待手机连接" :
                             "点右上角 + 扫描灯具";
}

static void show_home(void)
{
    reset_screen();
    settings_page = false;
    lv_obj_t *screen = lv_screen_active();
    lv_obj_t *actions = header(screen, 216);
    lv_obj_t *on = button(actions, "全开", global_control, (void *)1);
    lv_obj_set_style_bg_color(on, lv_color_hex(ACCENT_SOFT), 0);
    lv_obj_set_style_text_color(on, lv_color_hex(ACCENT), 0);
    button(actions, "全关", global_control, NULL);
    lv_obj_t *scan = button(actions, route == DIRECT ? LV_SYMBOL_PLUS : LV_SYMBOL_REFRESH, request_scan, NULL);
    lv_obj_set_size(scan, 46, 46);
    lv_obj_set_style_pad_all(scan, 0, 0);
    lv_obj_set_style_bg_color(scan, lv_color_hex(ACCENT_FILL), 0);
    lv_obj_set_style_text_color(scan, lv_color_hex(INK), 0);

    list = lv_obj_create(screen);
    lv_obj_set_size(list, LIST_W, CONTENT_H);
    lv_obj_align(list, LV_ALIGN_TOP_MID, 0, HEADER);
    lv_obj_set_style_bg_opa(list, LV_OPA_TRANSP, 0);
    lv_obj_set_style_border_width(list, 0, 0);
    lv_obj_set_style_pad_all(list, 0, 0);
    lv_obj_set_style_pad_row(list, 8, 0);
    lv_obj_set_flex_flow(list, LV_FLEX_FLOW_COLUMN);
    size_t shown = 0;
    for (size_t i = 0; i < lamp_count; i++) {
        if (in_scope(lamps[i].light.link, scope)) {
            make_card(i);
            shown++;
        }
    }
    if (!shown) {
        lv_obj_t *hint = caption(list, empty_hint(), MUTED);
        lv_obj_set_width(hint, lv_pct(100));
        lv_obj_set_style_pad_all(hint, 16, 0);
        lv_label_set_long_mode(hint, LV_LABEL_LONG_WRAP);
    }
    navigation(screen, PAGE_HOME);
}

static bool add_light(const Light *light)
{
    if (!light_valid(light) || lamp_count == LIGHT_LIMIT) {
        return false;
    }
    for (size_t i = 0; i < lamp_count; i++) {
        const Light *old = &lamps[i].light;
        if (old->link == light->link && old->group == light->group &&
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
    if (route == SYNCED) {
        note("手机灯库由手机同步，请切到板端直控后添加。");
        return;
    }
    (void)event;
    unsigned kind = lv_dropdown_get_selected(add_kind);
    unsigned group = lv_roller_get_selected(group_roller);
    Light light = {.brightness = 50, .kelvin = 5600, .min_kelvin = 2700, .max_kelvin = 6500};
    for (size_t i = 0; i < 3; i++) {
        light.address[i] = lv_roller_get_selected(hex_digits[2 * i]) << 4 |
                           lv_roller_get_selected(hex_digits[2 * i + 1]);
    }
    const uint8_t *a = light.address;
    if (kind == 3) {
        light.link = ELFIN;
        light.min_kelvin = 2800;
        snprintf(light.name, sizeof(light.name), "精灵 %02X%02X%02X", a[0], a[1], a[2]);
    } else if (kind == 2) {
        light.link = LYD;
        light.address[0] = lv_roller_get_selected(channel_roller) + 1;
        light.address[1] = light.address[2] = 0;
        light.group = group;
        snprintf(light.name, sizeof(light.name), "Mi150 CH%u %c", light.address[0], 'A' + group);
    } else {
        light.link = GC;
        light.group = group + 1;
        light.color_capable = kind == 1;
        snprintf(light.name, sizeof(light.name), "%s %02X%02X%02X",
                 light.color_capable ? "GCA30C" : "GC", a[0], a[1], a[2]);
    }
    note(add_light(&light) ? (kind == 3 ? "已添加，长按卡片对码" : "已添加") : "地址无效、重复或已满");
}

// Shows the rollers the chosen kind needs; the smart sprite starts from its common PID 2E2A00.
static void add_kind_changed(lv_event_t *event)
{
    (void)event;
    unsigned kind = lv_dropdown_get_selected(add_kind);
    lv_obj_set_hidden(hex_row, kind == 2);
    lv_obj_set_hidden(channel_roller, kind != 2);
    lv_obj_set_hidden(group_roller, kind == 3);
    lv_roller_set_options(group_roller, kind == 2 ? "A\nB\nC\nD\nE\nF" : "1\n2\n3\n4\n5\n6\n7\n8",
                          LV_ROLLER_MODE_NORMAL);
    if (kind == 3) {
        const uint8_t pid[] = {2, 0xe, 2, 0xa, 0, 0};
        for (size_t i = 0; i < 6; i++) {
            lv_roller_set_selected(hex_digits[i], pid[i], LV_ANIM_OFF);
        }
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
        lv_dropdown_get_selected_str(target, settings.saver, sizeof(settings.saver));
        drop_saver();
        break;
    case 4:
        requested_route = lv_dropdown_get_selected(target);
        return;
    case 5:
        settings.saver_seconds = saver_choices[lv_dropdown_get_selected(target)];
        break;
    case 6:
        settings.saver_image = lv_dropdown_get_selected(target);
        if (settings.saver_image && !saver_picture()) {
            note("还没有屏保图片，请从手机发送。");
        }
        drop_saver();
        break;
    }
    edited();
}

static void request_camera(lv_event_t *event)
{
    touch();
    if (!shutting_down && !camera_job) {
        camera_job = (uintptr_t)lv_event_get_user_data(event);
        note(camera_job <= 2 ? "正在连接相机…" : "发送中…");
    }
}

static void request_link(lv_event_t *event)
{
    touch();
    start_link((LinkJob)(uintptr_t)lv_event_get_user_data(event));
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

static lv_obj_t *dropdown(lv_obj_t *parent, const char *choices, unsigned value, uintptr_t key)
{
    lv_obj_t *object = lv_dropdown_create(parent);
    lv_obj_set_width(object, lv_pct(100));
    lv_obj_set_style_radius(object, 14, 0);
    lv_obj_set_style_border_width(object, 0, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(TRACK), 0);
    lv_dropdown_set_options(object, choices);
    lv_dropdown_set_selected(object, value);
    lv_obj_add_event_cb(object, setting_change, LV_EVENT_VALUE_CHANGED, (void *)key);
    return object;
}

static void form_button(lv_obj_t *form, const char *text, lv_event_cb_t callback, uintptr_t data)
{
    lv_obj_set_width(button(form, text, callback, (void *)data), lv_pct(100));
}

static lv_obj_t *roller(lv_obj_t *parent, const char *choices, lv_coord_t width)
{
    lv_obj_t *object = lv_roller_create(parent);
    lv_roller_set_options(object, choices, LV_ROLLER_MODE_NORMAL);
    lv_roller_set_visible_row_count(object, 3);
    lv_obj_set_width(object, width);
    lv_obj_set_style_border_width(object, 0, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(TRACK), 0);
    return object;
}

// The page panel below the header, concentric with the screen corners.
static lv_obj_t *page_panel(lv_obj_t *screen)
{
    lv_obj_t *form = lv_obj_create(screen);
    lv_obj_set_size(form, LIST_W, FORM_HEIGHT);
    lv_obj_align(form, LV_ALIGN_TOP_MID, 0, HEADER);
    lv_obj_set_style_bg_color(form, lv_color_hex(SURFACE), 0);
    lv_obj_set_style_border_width(form, 0, 0);
    lv_obj_set_style_radius(form, PANEL_RADIUS, 0);
    lv_obj_set_style_clip_corner(form, true, 0);
    lv_obj_set_style_pad_all(form, PANEL_PAD, 0);
    lv_obj_set_style_pad_row(form, 10, 0);
    return form;
}

// Rounded rectangles concentric with the panel: panel radius minus its padding.
static void camera_button(const char *text, unsigned fill, unsigned ink, uintptr_t job)
{
    lv_obj_t *object = button(camera_box, text, request_camera, (void *)job);
    lv_obj_set_width(object, lv_pct(100));
    lv_obj_set_flex_grow(object, 1);
    lv_obj_set_style_radius(object, PANEL_RADIUS - PANEL_PAD, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(fill), 0);
    lv_obj_set_style_text_color(object, lv_color_hex(ink), 0);
}

typedef struct { int year, month, day, hour, minute; } Clock;
static lv_obj_t *clock_pickers[5];

static int from_bcd(uint8_t value)
{
    return (value & 15) > 9 ? -1 : 10 * (value >> 4) + (value & 15);
}

static uint8_t to_bcd(int value)
{
    return (value / 10 << 4) | (value % 10);
}

static bool valid_clock(Clock value)
{
    static const int days[] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    return value.year >= 2000 && value.year <= 2099 && value.month >= 1 && value.month <= 12 &&
           value.day >= 1 && value.day <= days[value.month - 1] + (value.month == 2 && value.year % 4 == 0) &&
           value.hour >= 0 && value.hour < 24 && value.minute >= 0 && value.minute < 60;
}

static bool read_clock(Clock *value)
{
    const uint8_t first = 0x00;
    uint8_t regs[11];
    if (!rtc || i2c_master_transmit_receive(rtc, &first, 1, regs, sizeof(regs), 20) != ESP_OK ||
        (regs[0] & 0x20) || (regs[4] & 0x80)) {
        return false;
    }
    const bool am_pm = (regs[0] & 2) != 0;
    int hour = from_bcd(regs[6] & (am_pm ? 0x1f : 0x3f));
    if (am_pm) {
        if (hour < 1 || hour > 12) {
            return false;
        }
        hour = hour % 12 + ((regs[6] & 0x20) ? 12 : 0);
    }
    const int year = from_bcd(regs[10]);
    const int seconds = from_bcd(regs[4] & 0x7f);
    const Clock clock = {
        2000 + year, from_bcd(regs[9] & 0x1f), from_bcd(regs[7] & 0x3f),
        hour, from_bcd(regs[5] & 0x7f),
    };
    if (year > 99 || seconds < 0 || seconds >= 60 || !valid_clock(clock)) {
        return false;
    }
    *value = clock;
    return true;
}

static bool write_clock(Clock value)
{
    const uint8_t reg = 0x00;
    uint8_t control;
    if (!rtc || i2c_master_transmit_receive(rtc, &reg, 1, &control, 1, 20) != ESP_OK) {
        return false;
    }
    struct tm day = {.tm_year = value.year - 1900, .tm_mon = value.month - 1, .tm_mday = value.day};
    if (mktime(&day) == (time_t)-1) {
        return false;
    }
    const uint8_t mode[] = {reg, control & ~0x22};
    const uint8_t data[] = {0x04, 0, to_bcd(value.minute), to_bcd(value.hour), to_bcd(value.day),
                            day.tm_wday, to_bcd(value.month), to_bcd(value.year - 2000)};
    return i2c_master_transmit(rtc, mode, sizeof(mode), 20) == ESP_OK &&
           i2c_master_transmit(rtc, data, sizeof(data), 20) == ESP_OK;
}

static void update_label(lv_obj_t *label, const char *text)
{
    if (strcmp(lv_label_get_text(label), text)) {
        lv_label_set_text(label, text);
    }
}

static void refresh_control_center(void)
{
    center_updated_us = esp_timer_get_time();
    Clock clock;
    if (read_clock(&clock)) {
        char time[20], date[30];
        snprintf(time, sizeof(time), "%02d:%02d", clock.hour, clock.minute);
        snprintf(date, sizeof(date), "%04d-%02d-%02d", clock.year, clock.month, clock.day);
        update_label(center_time, time);
        update_label(center_date, date);
    } else {
        update_label(center_time, "--:--");
        update_label(center_date, rtc ? "点击设置时间" : "时钟不可用");
    }

    const uint8_t status_reg = 0x00, gauge_reg = 0xa4;
    uint8_t flags, percent;
    if (!pmu || i2c_master_transmit_receive(pmu, &status_reg, 1, &flags, 1, 20) != ESP_OK) {
        update_label(center_battery, "电量不可用");
    } else if (!(flags & 0x08)) {
        update_label(center_battery, flags & 0x20 ? "USB 供电" : "未接电池");
    } else if (i2c_master_transmit_receive(pmu, &gauge_reg, 1, &percent, 1, 20) == ESP_OK && percent <= 100) {
        char text[24];
        snprintf(text, sizeof(text), LV_SYMBOL_BATTERY_FULL " %u%%", (unsigned)percent);
        update_label(center_battery, text);
    } else {
        update_label(center_battery, "电量不可用");
    }
    update_label(center_phone, relay_connected() ? "手机已连接" : "手机未连接");
}

static void close_control_center(lv_event_t *event)
{
    if (settings_page) {
        show_settings(event);
    } else {
        show_home();
    }
}

static void save_clock(lv_event_t *event)
{
    touch();
    const Clock clock = {
        2000 + lv_roller_get_selected(clock_pickers[0]), 1 + lv_roller_get_selected(clock_pickers[1]),
        1 + lv_roller_get_selected(clock_pickers[2]), lv_roller_get_selected(clock_pickers[3]),
        lv_roller_get_selected(clock_pickers[4]),
    };
    lv_obj_t *error = lv_event_get_user_data(event);
    if (!valid_clock(clock)) {
        lv_label_set_text(error, "请选择有效日期");
    } else if (!write_clock(clock)) {
        lv_label_set_text(error, "时钟写入失败");
    } else {
        show_control_center(NULL);
    }
}

static lv_obj_t *clock_picker(lv_obj_t *row, int first, int count, int selected, int width)
{
    char options[500];
    size_t used = 0;
    for (int i = 0; i < count; ++i) {
        used += snprintf(options + used, sizeof(options) - used, i ? "\n%02d" : "%02d", first + i);
    }
    lv_obj_t *picker = roller(row, options, width);
    lv_roller_set_selected(picker, selected - first, LV_ANIM_OFF);
    return picker;
}

static void show_clock_settings(lv_event_t *event)
{
    (void)event;
    Clock value = {2026, 1, 1, 0, 0};
    read_clock(&value);
    reset_screen();
    lv_obj_t *screen = lv_screen_active();
    lv_obj_align(caption(screen, "设置日期和时间", INK), LV_ALIGN_TOP_MID, 0, 30);
    lv_obj_t *date = plain_box(screen);
    lv_obj_set_size(date, 300, LV_SIZE_CONTENT);
    lv_obj_align(date, LV_ALIGN_TOP_MID, 0, 80);
    lv_obj_set_flex_flow(date, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(date, LV_FLEX_ALIGN_SPACE_EVENLY, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    clock_pickers[0] = clock_picker(date, 2000, 100, value.year, 98);
    clock_pickers[1] = clock_picker(date, 1, 12, value.month, 66);
    clock_pickers[2] = clock_picker(date, 1, 31, value.day, 66);
    lv_obj_t *time = plain_box(screen);
    lv_obj_set_size(time, 200, LV_SIZE_CONTENT);
    lv_obj_align(time, LV_ALIGN_TOP_MID, 0, 203);
    lv_obj_set_flex_flow(time, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(time, LV_FLEX_ALIGN_SPACE_EVENLY, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    clock_pickers[3] = clock_picker(time, 0, 24, value.hour, 72);
    caption(time, ":", MUTED);
    clock_pickers[4] = clock_picker(time, 0, 60, value.minute, 72);
    lv_obj_t *error = caption(screen, "", ACCENT);
    lv_obj_align(error, LV_ALIGN_TOP_MID, 0, 320);
    lv_obj_align(button(screen, "返回", show_control_center, NULL), LV_ALIGN_BOTTOM_MID, -73, -24);
    lv_obj_align(button(screen, "保存时间", save_clock, error), LV_ALIGN_BOTTOM_MID, 65, -24);
}

static void show_control_center(lv_event_t *event)
{
    (void)event;
    if (shutting_down) {
        return;
    }
    reset_screen();
    lv_obj_t *screen = lv_screen_active();
    center_time = caption(screen, "", INK);
    lv_obj_align(center_time, LV_ALIGN_TOP_MID, 0, 46);
    lv_obj_set_style_text_font(center_time, &lv_font_montserrat_24, 0);
    lv_obj_set_style_transform_scale(center_time, 512, 0);
    lv_obj_set_style_transform_pivot_x(center_time, lv_pct(50), 0);
    lv_obj_set_style_transform_pivot_y(center_time, lv_pct(50), 0);
    lv_obj_t *date = button(screen, "", show_clock_settings, NULL);
    lv_obj_set_size(date, 218, 42);
    lv_obj_align(date, LV_ALIGN_TOP_MID, 0, 98);
    lv_obj_set_clickable(date, rtc != NULL);
    center_date = lv_obj_get_child(date, 0);
    center_battery = caption(screen, "", INK);
    center_phone = caption(screen, "", MUTED);
    lv_obj_align(center_battery, LV_ALIGN_TOP_MID, -85, 163);
    lv_obj_align(center_phone, LV_ALIGN_TOP_MID, 85, 163);
    lv_obj_t *camera = button(screen, LV_SYMBOL_VIDEO "  相机控制", show_camera, NULL);
    lv_obj_set_size(camera, LIST_W - 16, 118);
    lv_obj_set_style_radius(camera, PANEL_RADIUS - PANEL_PAD, 0);
    lv_obj_set_style_bg_color(camera, lv_color_hex(ACCENT_SOFT), 0);
    lv_obj_set_style_text_color(camera, lv_color_hex(ACCENT), 0);
    lv_obj_align(camera, LV_ALIGN_TOP_MID, 0, 214);
    lv_obj_align(button(screen, "返回", close_control_center, NULL), LV_ALIGN_BOTTOM_MID, 0, -24);
    refresh_control_center();
}

static void open_control_center(void *data)
{
    (void)data;
    show_control_center(NULL);
}

static void control_center_gesture(lv_event_t *event)
{
    static bool started_at_top;
    lv_indev_t *input = lv_event_get_target(event);
    if (lv_event_get_code(event) == LV_EVENT_PRESSED) {
        lv_point_t point;
        lv_indev_get_point(input, &point);
        started_at_top = status && point.y <= 42 && (!saver_overlay || lv_obj_is_hidden(saver_overlay));
    } else if (started_at_top && status && !center_time) {
        started_at_top = false;
        lv_indev_wait_release(input);
        lv_async_call(open_control_center, NULL);
    }
}

static void rec_tick(lv_timer_t *timer)
{
    (void)timer;
    if (rec_label && recording) {
        unsigned seconds = (esp_timer_get_time() - rec_started) / 1000000;
        char text[40];
        snprintf(text, sizeof(text), "● REC %02u:%02u:%02u", seconds / 3600, seconds / 60 % 60, seconds % 60);
        lv_label_set_text(rec_label, text);
    }
}

// A red ring along the rounded screen edge while recording; on the top layer so it survives page changes.
static void show_recording(void)
{
    if (!rec_ring) {
        rec_ring = lv_obj_create(lv_layer_top());
        lv_obj_set_size(rec_ring, SCREEN_W, SCREEN_H);
        lv_obj_center(rec_ring);
        lv_obj_set_style_bg_opa(rec_ring, LV_OPA_TRANSP, 0);
        lv_obj_set_style_border_color(rec_ring, lv_color_hex(0xff2d2d), 0);
        lv_obj_set_style_border_width(rec_ring, 8, 0);
        lv_obj_set_style_radius(rec_ring, SCREEN_RADIUS, 0);
        lv_obj_set_clickable(rec_ring, false);
        lv_obj_set_scrollable(rec_ring, false);
        lv_timer_create(rec_tick, 250, NULL);
    }
    lv_obj_set_hidden(rec_ring, !recording || corner_ring);
}

// Pair or reconnect until the camera answers, then shutter above a record button that turns into stop.
static void fill_camera(void)
{
    lv_obj_clean(camera_box);
    rec_label = NULL;
    lv_obj_set_flex_flow(camera_box, LV_FLEX_FLOW_COLUMN);
    lv_obj_set_flex_align(camera_box, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_set_style_pad_row(camera_box, 14, 0);
    if (!camera_connected) {
        camera_button(LV_SYMBOL_BLUETOOTH " 配对尼康", ACCENT_FILL, INK, 1);
        camera_button(LV_SYMBOL_REFRESH " 重新连接", TRACK, INK, 2);
        return;
    }
    camera_button("拍照", TRACK, INK, 3);
    if (recording) {
        camera_button(LV_SYMBOL_STOP " 停止", ACCENT_FILL, INK, 4);
        rec_label = caption(camera_box, "", 0xff2d2d);
        rec_tick(NULL);
    } else {
        camera_button("● 录像", ACCENT_SOFT, ACCENT, 4);
    }
}

static void show_camera(lv_event_t *event)
{
    (void)event;
    reset_screen();
    lv_obj_t *screen = lv_screen_active();
    header(screen, 0);
    camera_box = page_panel(screen);
    lv_obj_set_scrollable(camera_box, false);
    fill_camera();
    lv_obj_align(button(screen, "返回控制中心", show_control_center, NULL), LV_ALIGN_BOTTOM_MID, 0, -15);
}

static void update_calibration(lv_event_t *event)
{
    touch();
    calibration_radius = lv_slider_get_value(lv_event_get_target(event));
    lv_obj_set_style_radius(corner_ring, calibration_radius, 0);
    lv_label_set_text_fmt(lv_event_get_user_data(event), "R = %d px", (int)calibration_radius);
}

static void show_calibration(lv_event_t *event)
{
    (void)event;
    reset_screen();
    lv_obj_t *screen = lv_screen_active();
    if (rec_ring) {
        lv_obj_set_hidden(rec_ring, true);
    }
    // Draw the test outline across the full panel, including radii below the UI radius.
    lv_obj_set_style_radius(screen, 0, 0);
    corner_ring = plain_box(screen);
    lv_obj_set_size(corner_ring, SCREEN_W, SCREEN_H);
    lv_obj_center(corner_ring);
    lv_obj_set_clickable(corner_ring, false);
    lv_obj_set_style_border_color(corner_ring, lv_color_hex(0xff0000), 0);
    lv_obj_set_style_border_width(corner_ring, 2, 0);
    lv_obj_set_style_radius(corner_ring, calibration_radius, 0);

    lv_obj_align(caption(screen, "屏幕圆角校准", INK), LV_ALIGN_CENTER, 0, -98);
    lv_obj_t *value = caption(screen, "", ACCENT);
    lv_label_set_text_fmt(value, "R = %d px", (int)calibration_radius);
    lv_obj_align(value, LV_ALIGN_CENTER, 0, -48);
    lv_obj_t *slider = lv_slider_create(screen);
    lv_obj_set_size(slider, 280, 24);
    lv_obj_align(slider, LV_ALIGN_CENTER, 0, 4);
    lv_slider_set_range(slider, 0, CALIBRATION_RADIUS_MAX);
    lv_slider_set_value(slider, calibration_radius, LV_ANIM_OFF);
    lv_obj_add_event_cb(slider, update_calibration, LV_EVENT_VALUE_CHANGED, value);
    lv_obj_align(caption(screen, "拖动滑块，让红线贴合屏幕四角", INK), LV_ALIGN_CENTER, 0, 56);
    lv_obj_align(button(screen, "返回设置", show_settings, NULL), LV_ALIGN_CENTER, 0, 117);
}

static void change_display_brightness(lv_event_t *event)
{
    touch();
    display_brightness = lv_slider_get_value(lv_event_get_target(event));
    bsp_display_brightness_set(display_brightness);
    lv_label_set_text_fmt(lv_event_get_user_data(event), "屏幕亮度 %u%%", (unsigned)display_brightness);
    edited();
}

static void show_settings(lv_event_t *event)
{
    (void)event;
    reset_screen();
    settings_page = true;
    lv_obj_t *screen = lv_screen_active();
    lv_obj_t *off = button(header(screen, 118), LV_SYMBOL_POWER " 关机", request_shutdown, NULL);
    lv_obj_set_style_text_color(off, lv_color_hex(ACCENT), 0);

    lv_obj_t *form = page_panel(screen);
    lv_obj_set_flex_flow(form, LV_FLEX_FLOW_COLUMN);

    lv_obj_t *brightness = caption(form, "", INK);
    lv_obj_set_style_margin_left(brightness, 12, 0);
    lv_label_set_text_fmt(brightness, "屏幕亮度 %u%%", (unsigned)display_brightness);
    lv_obj_t *slider = lv_slider_create(form);
    lv_obj_set_size(slider, lv_pct(92), 20);
    lv_obj_set_style_margin_hor(slider, 12, 0);
    lv_obj_set_ext_click_area(slider, 8);
    lv_slider_set_range(slider, DISPLAY_MIN, DISPLAY_MAX);
    lv_slider_set_value(slider, display_brightness, LV_ANIM_OFF);
    lv_obj_add_event_cb(slider, change_display_brightness, LV_EVENT_VALUE_CHANGED, brightness);
    form_button(form, "屏幕圆角校准", show_calibration, 0);
    caption(form, "控制方式", ACCENT);
    dropdown(form, "板端直控\n手机转发\n手机灯库（同步后板端直控）", requested_route, 4);
    dropdown(form, "全部品牌\n仅影器\n仅轻装时代", scope, 0);
    form_button(form, LV_SYMBOL_REFRESH "  同步手机灯库", request_link, LINK_SYNC);

    caption(form, "屏保", ACCENT);
    unsigned seconds = 0;
    while (saver_choices[seconds] != settings.saver_seconds) {
        seconds++;
    }
    dropdown(form, "无操作 15 秒后\n无操作 30 秒后\n无操作 1 分钟后\n无操作 2 分钟后\n"
                   "无操作 5 分钟后\n无操作 10 分钟后\n不进入屏保", seconds, 5);
    dropdown(form, "显示文字\n显示图片", settings.saver_image, 6);
    // A text saved by older firmware stays selectable as the first choice.
    const char *presets = "LightHub\n元火摄影\n拍摄中\n请勿打扰\nON AIR";
    lv_obj_t *saver_text = dropdown(form, presets, 0, 3);
    int32_t index = lv_dropdown_get_option_index(saver_text, settings.saver);
    if (index < 0) {
        char texts[sizeof(settings.saver) + 64];
        snprintf(texts, sizeof(texts), "%s\n%s", settings.saver, presets);
        lv_dropdown_set_options(saver_text, texts);
        index = 0;
    }
    lv_dropdown_set_selected(saver_text, index);
    form_button(form, LV_SYMBOL_IMAGE "  从手机接收图片", request_link, LINK_IMAGE);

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

    caption(form, "添加广播灯", ACCENT);
    add_kind = dropdown(form, "影器白光灯\nGCA30C 彩光\nMi150 MODE2\n智能精灵", 0, 7);
    lv_obj_add_event_cb(add_kind, add_kind_changed, LV_EVENT_VALUE_CHANGED, NULL);
    hex_row = plain_box(form);
    lv_obj_set_size(hex_row, lv_pct(100), LV_SIZE_CONTENT);
    lv_obj_set_flex_flow(hex_row, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(hex_row, LV_FLEX_ALIGN_SPACE_BETWEEN, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    for (size_t i = 0; i < 6; i++) {
        hex_digits[i] = roller(hex_row, "0\n1\n2\n3\n4\n5\n6\n7\n8\n9\nA\nB\nC\nD\nE\nF", 48);
    }
    lv_obj_t *pick_row = plain_box(form);
    lv_obj_set_size(pick_row, lv_pct(100), LV_SIZE_CONTENT);
    lv_obj_set_flex_flow(pick_row, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(pick_row, LV_FLEX_ALIGN_START, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_set_style_pad_column(pick_row, 10, 0);
    static char channels[100 * 4];
    if (!channels[0]) {
        for (unsigned c = 1, used = 0; c <= 100; c++) {
            used += snprintf(channels + used, sizeof(channels) - used, c < 100 ? "%u\n" : "%u", c);
        }
    }
    channel_roller = roller(pick_row, channels, 96);
    group_roller = roller(pick_row, "", 72);
    lv_obj_t *add = button(pick_row, LV_SYMBOL_PLUS " 添加", add_broadcast, NULL);
    lv_obj_set_flex_grow(add, 1);
    lv_obj_set_style_bg_color(add, lv_color_hex(ACCENT_FILL), 0);
    lv_obj_set_style_text_color(add, lv_color_hex(INK), 0);
    add_kind_changed(NULL);

    navigation(screen, PAGE_SETTINGS);
}

static void init_motion_and_power(void)
{
    // The BSP owns the bus and picks its port (CONFIG_BSP_I2C_NUM); never hardcode it.
    i2c_master_bus_handle_t bus = bsp_i2c_get_handle();
    if (!bus) {
        return;
    }
    i2c_device_config_t config = {
        .dev_addr_length = I2C_ADDR_BIT_LEN_7, .device_address = 0x34, .scl_speed_hz = 400000
    };
    if (i2c_master_probe(bus, config.device_address, 25) == ESP_OK) {
        i2c_master_bus_add_device(bus, &config, &pmu);
    }
    config.device_address = 0x51;
    if (i2c_master_probe(bus, config.device_address, 25) == ESP_OK) {
        i2c_master_bus_add_device(bus, &config, &rtc);
    }
    ESP_LOGI("console", "control center sensors: rtc=%d pmu=%d", rtc != NULL, pmu != NULL);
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
    if (settings.saver_seconds && now - activity_us > (int64_t)settings.saver_seconds * 1000000) {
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
        snprintf(text, sizeof(text), "直连灯已连接 %d/%d 台", connected, found);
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

// Copies UTF-8 text, cutting at a character boundary.
static void copy_text(char *out, size_t capacity, const uint8_t *text, size_t size)
{
    size_t n = size < capacity - 1 ? size : capacity - 1;
    while (n && n < size && (text[n] & 0xc0) == 0x80) {
        n--;
    }
    for (size_t i = 0; i < n; i++) {
        out[i] = text[i] < 32 ? '?' : text[i];
    }
    out[n] = '\0';
}

static bool take_text(const RelayMessage *message, size_t *cursor, char *out, size_t capacity)
{
    if (*cursor >= message->size || *cursor + 1 + message->data[*cursor] > message->size) {
        return false;
    }
    copy_text(out, capacity, message->data + *cursor + 1, message->data[*cursor]);
    *cursor += 1 + message->data[*cursor];
    return true;
}

static bool hex_bytes(const char *text, uint8_t *out, size_t count)
{
    if (strlen(text) != count * 2 || strspn(text, "0123456789abcdefABCDEF") != count * 2) {
        return false;
    }
    for (size_t i = 0; i < count; i++) {
        unsigned byte;
        sscanf(text + 2 * i, "%2x", &byte);
        out[i] = byte;
    }
    return true;
}

// "AA:BB:CC:DD:EE:FF" into NimBLE's little-endian address bytes.
static bool mac_bytes(const char *text, uint8_t out[6])
{
    unsigned b[6];
    char trailing;
    if (strlen(text) != 17 || sscanf(text, "%2x:%2x:%2x:%2x:%2x:%2x%c", &b[0], &b[1], &b[2], &b[3], &b[4], &b[5],
                                     &trailing) != 6) {
        return false;
    }
    for (int i = 0; i < 6; i++) {
        out[i] = b[5 - i];
    }
    return true;
}

static bool light_from_phone(Light *light, const char *brand, uint8_t caps, uint16_t min, uint16_t max,
                             const char *address, uint8_t channel, uint8_t group, const char *name)
{
    *light = (Light){.brightness = 50, .address_type = ADDRESS_UNKNOWN,
                     .min_kelvin = min >= 1000 && min <= max ? min : 2700,
                     .max_kelvin = max <= 20000 && min <= max ? max : 6500};
    snprintf(light->name, sizeof(light->name), "%s", name);
    const bool hsi = caps & 8u;
    bool ok;
    if (!strcmp(brand, "GCSYNC")) {
        light->link = GC;
        light->group = 2;
        light->color_capable = hsi;
        light->min_kelvin = clamp16(light->min_kelvin, 2700, 6500);
        light->max_kelvin = clamp16(light->max_kelvin, light->min_kelvin, 6500);
        ok = hex_bytes(address, light->address, 3);
    } else if (!strcmp(brand, "LTF") && channel >= 1 && channel <= 100) {
        light->link = LYD;
        light->address[0] = channel;
        light->group = group;
        light->color_capable = hsi;
        light->max_kelvin = clamp16(light->max_kelvin, light->min_kelvin, 9900);
        ok = group < 6;
    } else if (!strcmp(brand, "ELFIN")) {
        light->link = ELFIN;
        ok = hex_bytes(address[0] ? address : "2E2A00", light->address, 3);
    } else {
        static const struct {
            const char *brand;
            Link link;
            bool color;
        } gatt[] = {{"LTF", LTF, true}, {"SJTY", SJTY, false}, {"ULANZI", ULANZI, true},
                    {"YONGNUO", YONGNUO, true}, {"ZHIYUN", ZHIYUN, false}, {"NANLINK", NANLINK, true},
                    {"GODOX", GODOX, true}, {"JINBEI", JINBEI, true}, {"LUMIN", LUMIN, true},
                    {"VILTROX", VILTROX, false}, {"AMARAN", SIDUS, true}};
        ok = false;
        for (size_t i = 0; i < sizeof(gatt) / sizeof(gatt[0]) && !ok; i++) {
            if (!strcmp(brand, gatt[i].brand)) {
                light->link = gatt[i].link;
                light->color_capable = hsi && gatt[i].color;
                ok = mac_bytes(address, light->address);
            }
        }
        light->group = light->link == ZHIYUN && (strstr(name, "X100") || strstr(name, "PL105"));
    }
    light->kelvin = clamp16(5600, light->min_kelvin, light->max_kelvin);
    if (!light->name[0]) {
        snprintf(light->name, sizeof(light->name), "%s", brand);
    }
    return ok && light_valid(light);
}

static void finish_sync(void)
{
    const size_t count = incoming_count;
    for (size_t i = 0; i < count; i++) {
        kept[1][i] = (Lamp){.light = incoming[i]};
    }
    kept_count[1] = count;
    const bool mesh_saved = !incoming_mesh || radio_mesh_set(&incoming_network, incoming_nodes);
    if (route == SYNCED) {
        memcpy(lamps, kept[1], sizeof(lamps));
        lamp_count = count;
        memset(pending, 0, sizeof(pending));
        memset(failure, 0, sizeof(failure));
    } else if (route == DIRECT) {
        requested_route = SYNCED;
    }
    edited();
    end_link();
    char text[MAX_STATUS];
    snprintf(text, sizeof(text), "已同步 %u 台%s%s", (unsigned)count,
             incoming_skipped ? "，不支持的灯留在手机转发。" : "。", mesh_saved ? "" : "Mesh 密钥保存失败。");
    note(text);
    if (list) {
        show_home();
    }
}

// Mesh block after the name: element u16 · AppKey 16 · NetKey 16 · IV index u32 · console unicast u16 ·
// NANLINK channel u16 · NANLINK flags u8, integers little-endian. The lamp's node is stored at slot
// incoming_count, which Light.group records.
static bool read_mesh_block(const RelayMessage *message, size_t cursor, Light *light)
{
    const uint8_t *data = message->data + cursor;
    if (message->size - cursor != 43) {
        return false;
    }
    MeshNode node = {.element = le16(data), .channel = le16(data + 40),
                     .flags = data[42] & (MESH_LIGHT_TYPE | MESH_WAND)};
    MeshNetwork network = {.iv_index = le32(data + 34), .source = le16(data + 38)};
    memcpy(node.app_key, data + 2, 16);
    memcpy(network.net_key, data + 18, 16);
    if (!node.element || node.element >= 0x8000 || !network.source || network.source >= 0x8000) {
        return false;
    }
    if (light->link == NANLINK && !(node.flags & MESH_WAND)) {
        light->color_capable = false; // only the wand takes HSI frames
    }
    light->group = incoming_count;
    incoming_nodes[incoming_count] = node;
    incoming_network = network;
    return true;
}

static void read_sync_record(const RelayMessage *message)
{
    const uint8_t *data = message->data;
    if (message->size < 2) {
        return;
    }
    const uint8_t index = data[0], total = data[1];
    if (index == 0) {
        incoming_count = 0;
        incoming_skipped = 0;
        incoming_mesh = false;
        memset(incoming_nodes, 0, sizeof(incoming_nodes));
    }
    if (total) {
        char brand[16], address[24], name[NAME_SIZE];
        size_t cursor = 2;
        Light light;
        bool ok = take_text(message, &cursor, brand, sizeof(brand)) && cursor + 5 <= message->size;
        const uint8_t caps = ok ? data[cursor] : 0;
        const uint16_t min = ok ? le16(data + cursor + 1) : 0, max = ok ? le16(data + cursor + 3) : 0;
        cursor += 5;
        ok = ok && take_text(message, &cursor, address, sizeof(address)) && cursor + 2 <= message->size;
        const uint8_t channel = ok ? data[cursor] : 0, group = ok ? data[cursor + 1] : 0;
        cursor += 2;
        ok = ok && take_text(message, &cursor, name, sizeof(name)) &&
             light_from_phone(&light, brand, caps, min, max, address, channel, group, name);
        const bool meshed = ok && link_uses_mesh(light.link);
        ok = ok && (meshed ? incoming_count < LIGHT_LIMIT && read_mesh_block(message, cursor, &light)
                           : cursor == message->size);
        bool duplicate = false;
        for (size_t i = 0; ok && i < incoming_count; i++) {
            duplicate |= incoming[i].link == light.link && (meshed || incoming[i].group == light.group) &&
                         !memcmp(incoming[i].address, light.address, sizeof(light.address));
        }
        incoming_mesh |= ok && meshed && !duplicate;
        if (ok && !duplicate && incoming_count < LIGHT_LIMIT) {
            incoming[incoming_count++] = light;
        } else {
            incoming_skipped++;
        }
    }
    if (index + 1 >= total) {
        finish_sync();
    }
}

static void read_picture_message(const RelayMessage *message)
{
    const uint8_t *data = message->data;
    bool ok = false;
    if (message->type == 0x0a && message->size == 4) {
        image_size = le32(data);
        image_received = 0;
        ok = saver_begin(image_size);
        note(ok ? "正在接收屏保图片…" : "图片太大，请换一张。");
    } else if (message->type == 0x0b && message->size > 4) {
        ok = image_size && saver_chunk(le32(data), data + 4, message->size - 4u);
        if (ok) {
            const unsigned before = image_received * 10 / image_size;
            image_received += message->size - 4u;
            if (image_received * 10 / image_size != before) {
                char text[MAX_STATUS];
                snprintf(text, sizeof(text), "正在接收屏保图片 %u%%", (unsigned)(image_received * 100 / image_size));
                note(text);
            }
        }
    } else if (message->type == 0x0c && message->size == 4) {
        ok = image_size && saver_finish(le32(data));
        image_size = 0;
        if (ok) {
            settings.saver_image = 1;
            edited();
            drop_saver();
            if (link_job == LINK_IMAGE) {
                link_job = LINK_CLOSING;
                link_deadline = esp_timer_get_time() + 1000000;
            }
        }
        note(ok ? "屏保图片已更新。" : "图片校验或解码失败，请重新发送。");
    } else {
        return;
    }
    const uint8_t ack[] = {message->seq, ok ? 0 : 4};
    relay_send(6, ++relay_seq, ack, sizeof(ack));
}

static void read_phone_message(const RelayMessage *message)
{
    const uint8_t *data = message->data;
    if (phone_mode && message->type == 6 && message->size == 2) {
        // A phone that needed longer than the wait (reconnecting a lamp) still reports the result.
        for (size_t i = 0; i < lamp_count; i++) {
            if (late_seq[i] && late_seq[i] == data[0]) {
                late_seq[i] = 0;
                if (data[1] == 0) {
                    failure[i] = 0;
                    note("已完成");
                    card_update(i);
                }
            }
        }
    } else if (message->type == 9 && link_job == LINK_SYNC) {
        read_sync_record(message);
    } else if (message->type >= 0x0a && message->type <= 0x0c) {
        read_picture_message(message);
    } else if (phone_mode && message->type == 3 && message->size >= 1 && data[0] <= LIGHT_LIMIT) {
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
        memset(off_edits, 0, sizeof(off_edits));
        memset(late_seq, 0, sizeof(late_seq));
        memset(failure, 0, sizeof(failure));
        for (size_t i = 0; i < lamp_count; i++) {
            Light *light = &lamps[i].light;
            light->address[0] = data[cursor];
            light->address[1] = data[cursor + 1];
            relay_caps[i] = data[cursor + 2];
            light->min_kelvin = le16(data + cursor + 3);
            light->max_kelvin = le16(data + cursor + 5);
            if (light->min_kelvin > light->max_kelvin || light->max_kelvin > 20000) {
                relay_caps[i] &= ~2u;
                light->min_kelvin = light->max_kelvin = 5600;
            }
            unsigned len = data[cursor + 7];
            const uint8_t *label = data + cursor + 8;
            light->link = len >= 2 && label[0] == 'G' && label[1] == ' ' ? GC :
                          len >= 2 && label[0] == 'L' && label[1] == ' ' ? LTF : PHONE_OTHER;
            light->brightness = 50;
            light->kelvin = (light->min_kelvin + light->max_kelvin) / 2;
            light->color_capable = (relay_caps[i] & 8u) != 0;
            copy_text(light->name, sizeof(light->name), label, len);
            cursor += 8 + len;
        }
        note("手机转发已连接。");
        if (list) {
            show_home();
        }
    } else if (phone_mode && message->type == 4 && message->size == 13) {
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
            if (kelvin >= lamp->light.min_kelvin && kelvin <= lamp->light.max_kelvin) {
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
        int32_t lat, lon;
        uint32_t lat_bits = le32(data), lon_bits = le32(data + 4);
        memcpy(&lat, &lat_bits, sizeof(lat));
        memcpy(&lon, &lon_bits, sizeof(lon));
        if (lat >= -900000000 && lat <= 900000000 && lon >= -1800000000 && lon <= 1800000000) {
            char text[MAX_STATUS];
            snprintf(text, sizeof(text), "GPS %.6f, %.6f", lat / 1e7, lon / 1e7);
            note(text);
        }
    }
}

static void poll_link(void)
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
    if (connected && (!phone_ready || (phone_mode && scan_requested))) {
        scan_requested = false;
        const uint8_t hello[] = {1, 7, 'C', 'o', 'n', 's', 'o', 'l', 'e'};
        phone_ready = relay_send(1, ++relay_seq, hello, sizeof(hello)) &&
                      (!phone_mode || relay_send(2, ++relay_seq, NULL, 0)) &&
                      (link_job != LINK_SYNC || relay_send(8, ++relay_seq, NULL, 0));
        if (phone_ready && link_job) {
            note(link_job == LINK_SYNC ? "正在读取手机灯库…" : "手机已连接，请在 App 发送屏保图片。");
        }
    } else if (!connected && phone_ready) {
        phone_ready = false;
        image_size = 0;
        if (phone_mode) {
            phone_list_received = false;
            lamp_count = 0;
            memset(pending, 0, sizeof(pending));
            memset(off_edits, 0, sizeof(off_edits));
            note("手机已断开，请在 App 中重新连接。");
            if (list) {
                show_home();
            }
        } else if (link_job) {
            if (link_job != LINK_CLOSING) {
                note("手机已断开。");
            }
            end_link();
        }
    }
    if (link_job && !phone_mode && esp_timer_get_time() > link_deadline) {
        if (link_job != LINK_CLOSING) {
            note("等待手机超时，可在「我的」重试。");
        }
        end_link();
    }
    RelayMessage incoming_message;
    while (connected && relay_receive(&incoming_message, 0)) {
        read_phone_message(&incoming_message);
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
        if (!relay_receive(&reply, 100)) {
            continue;
        }
        if (reply.type == 6 && reply.size == 2 && reply.data[0] == sequence) {
            return reply.data[1] == 0;
        }
        // Other phone messages (state updates, late Acks) arriving meanwhile are handled, not dropped.
        bsp_display_lock(0);
        read_phone_message(&reply);
        bsp_display_unlock();
    }
    timed_out_seq = sequence;
    return false;
}

static void switch_route(void)
{
    const Route next = requested_route;
    if (link_job) {
        end_link();
    }
    if (next == RELAY) {
        radio_release_lights();
        if (!relay_set_active(true)) {
            requested_route = route;
            note("无法开启手机转发，请重试。");
            return;
        }
    }
    if (route == RELAY) {
        relay_set_active(false);
    } else {
        memcpy(kept[route == SYNCED], lamps, sizeof(lamps));
        kept_count[route == SYNCED] = lamp_count;
    }
    memset(lamps, 0, sizeof(lamps));
    lamp_count = 0;
    if (next != RELAY) {
        memcpy(lamps, kept[next == SYNCED], sizeof(lamps));
        lamp_count = kept_count[next == SYNCED];
        if (settings.route != next) {
            settings.route = next;
            edited();
        }
    }
    note(next == RELAY ? "打开 App 的「我的」连接小灯控台。" :
         next == SYNCED ? "手机灯库：点右上角刷新可重新同步。" : "已切换到板端直控。");
    route = next;
    phone_mode = route == RELAY;
    phone_ready = false;
    phone_list_received = false;
    scan_requested = false;
    asleep = false;
    memset(pending, 0, sizeof(pending));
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
    // LTF and LYD frames carry the whole state, so pending changes go out as one frame.
    if (!phone_mode && (lamp.light.link == LTF || lamp.light.link == LYD) && change != BIND) {
        dispatched = mask;
        change = STATE;
    }
    pending[index] &= ~dispatched;
    uint32_t sent_revision = revision[index];
    timed_out_seq = 0;
    const int64_t start = esp_timer_get_time();
    bsp_display_unlock();
    bool ok = phone_mode ? send_relay_change(&lamp, change) : radio_send(&lamp, change);
    ESP_LOGI("console", "%s index=%u link=%d change=%d start=%lld end=%lld result=%d",
             phone_mode ? "relay" : "direct", (unsigned)index, lamp.light.link, change,
             (long long)start, (long long)esp_timer_get_time(), ok);
    bsp_display_lock(0);
    if (!ok && sent_revision == revision[index]) {
        failure[index] = true;
        pending[index] = 0;
        note(timed_out_seq ? "手机仍在执行，稍候…" : "发送失败，请重试。");
    }
    late_seq[index] = ok ? 0 : timed_out_seq;
    if (!cards[index].dragging) {
        card_update(index);
    }
    return true;
}

static void boot_progress(lv_obj_t *bar, lv_obj_t *label, int percent, const char *stage)
{
    bsp_display_lock(0);
    lv_label_set_text(label, stage);
    lv_bar_set_value(bar, percent, LV_ANIM_ON);
    bsp_display_unlock();
    ESP_LOGI("console", "boot progress=%d%%", percent);
    // Let the display task render each transition even when initialization is fast.
    vTaskDelay(pdMS_TO_TICKS(220));
}

void app_main(void)
{
    lv_display_t *display = bsp_display_start();
    if (!display) {
        ESP_LOGE("console", "AMOLED initialization failed");
        return;
    }
    bsp_display_brightness_set(display_brightness);
    bsp_display_lock(0);
    lv_display_set_theme(display, lv_theme_default_init(display, lv_color_hex(ACCENT_FILL),
                         lv_color_hex(ACCENT_FILL), true, &ui_body_font));
    lv_obj_t *screen = lv_screen_active();
    lv_obj_set_style_bg_color(lv_layer_bottom(), lv_color_black(), 0);
    lv_obj_set_style_bg_opa(lv_layer_bottom(), LV_OPA_COVER, 0);
    lv_obj_set_style_bg_color(screen, lv_color_hex(BACKGROUND), 0);
    lv_obj_set_style_radius(screen, SCREEN_RADIUS, 0);
    lv_obj_set_style_clip_corner(screen, true, 0);
    lv_obj_set_style_text_font(screen, &ui_body_font, 0);
    lv_obj_set_style_text_color(screen, lv_color_hex(INK), 0);
    lv_obj_set_scrollable(screen, false);
    lv_obj_set_clickable(screen, true);

    lv_obj_t *title = caption(screen, "元火摄影箱", INK);
    lv_obj_set_style_text_letter_space(title, 4, 0);
    lv_obj_align(title, LV_ALIGN_CENTER, 0, -53);
    lv_obj_t *bar = lv_bar_create(screen);
    lv_obj_set_size(bar, 236, 12);
    lv_obj_align(bar, LV_ALIGN_CENTER, 0, 0);
    lv_obj_set_style_radius(bar, LV_RADIUS_CIRCLE, LV_PART_MAIN);
    lv_obj_set_style_radius(bar, LV_RADIUS_CIRCLE, LV_PART_INDICATOR);
    lv_obj_set_style_bg_color(bar, lv_color_hex(ACCENT_SOFT), LV_PART_MAIN);
    lv_obj_set_style_bg_color(bar, lv_color_hex(ACCENT), LV_PART_INDICATOR);
    lv_obj_set_style_anim_duration(bar, 160, 0);
    lv_obj_t *stage = caption(screen, "", MUTED);
    lv_obj_align(stage, LV_ALIGN_CENTER, 0, 39);
    bsp_display_unlock();

    boot_progress(bar, stage, 12, "正在读取设置");
    // Preserve the settings partition on any NVS initialization error.
    if (nvs_flash_init() == ESP_OK) {
        load_settings();
    }
    bsp_display_lock(0);
    bsp_display_brightness_set(display_brightness);
    bsp_display_unlock();
    boot_progress(bar, stage, 38, "正在初始化硬件");
    init_motion_and_power();
    boot_progress(bar, stage, 68, "正在启动蓝牙");
    const bool bluetooth_started = radio_start();
    boot_progress(bar, stage, 100, bluetooth_started ? "启动完成" : "蓝牙启动失败");

    bsp_display_lock(0);
    if (!bluetooth_started) {
        note("蓝牙启动失败。");
    }
    show_home();
    start_boot_button();
    lv_indev_t *input = bsp_display_get_input_dev();
    if (input) {
        lv_indev_add_event_cb(input, control_center_gesture, LV_EVENT_PRESSED, NULL);
        lv_indev_add_event_cb(input, control_center_gesture, LV_EVENT_GESTURE_DOWN, NULL);
    }
    bsp_display_unlock();
    ESP_LOGI("console", "ready route=%d lamps=%u synced=%u saver=%us display=%u%%",
             requested_route, (unsigned)lamp_count, (unsigned)kept_count[1], settings.saver_seconds,
             (unsigned)display_brightness);

    while (true) {
        bsp_display_lock(0);
        if ((phone_mode || link_job) && !shutting_down) {
            poll_link();
        }
        if (!shutting_down) {
            motion_and_saver();
            if (center_time && (!saver_overlay || lv_obj_is_hidden(saver_overlay)) &&
                esp_timer_get_time() - center_updated_us >= 1000000) {
                refresh_control_center();
            }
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
        if (!shutting_down && requested_route != route) {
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
        bool scan = scan_requested && route == DIRECT;
        uintptr_t camera = camera_job;
        bsp_display_unlock();
        if (camera) {
            bool ok = camera <= 2 ? radio_camera_connect(camera == 1) : radio_camera_trigger(camera == 4);
            bsp_display_lock(0);
            camera_job = 0;
            if (camera <= 2 || !ok) {
                camera_connected = ok;
                recording = false;
            } else if (camera == 4) {
                recording = !recording;
                rec_started = esp_timer_get_time();
            }
            show_recording();
            note(!ok ? "相机无响应，请重新连接" : camera <= 2 ? "相机已连接" :
                 camera == 3 ? "已拍照" : recording ? "录像中" : "录像已停止");
            if (camera_box) {
                fill_camera();
            }
            bsp_display_unlock();
        } else if (scan) {
            run_scan();
        }
        vTaskDelay(pdMS_TO_TICKS(25));
    }
}
