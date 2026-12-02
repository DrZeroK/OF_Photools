#include "audio.h"
#include "console.h"
#include "radio.h"
#include "relay.h"
#include "saver.h"
#include "ui_assets.h"
#include "bsp/esp-bsp.h"
#include "bsp/touch.h"
#include "driver/gpio.h"
#include "driver/i2c_master.h"
#include "esp_heap_caps.h"
#include "esp_lcd_touch.h"
#include "esp_log.h"
#include "esp_lvgl_port.h"
#include "esp_lvgl_port_touch.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "lvgl.h"
#include "nvs_flash.h"
#include "qmi8658.h"
#include <math.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

enum { BRIGHTNESS_MIN = 1, MAX_STATUS = 160, LINK_SECONDS = 180 };
enum { DISPLAY_MIN = 10, DISPLAY_DEFAULT = 50, DISPLAY_MAX = 100 };
enum {
    ACCENT = 0xff7377, ACCENT_FILL = 0x9e292d, ACCENT_SOFT = 0x42171c, INK = 0xeeeeef,
    MUTED = 0xa7a7b0, SURFACE = 0x111114, TRACK = 0x222226, SWITCH_OFF = 0x36363c,
    SCREEN_W = 368, SCREEN_H = 448, SCREEN_RADIUS = 56, BACKGROUND = 0x000000,
    HEADER = 64, EDGE = 8,
    PANEL_RADIUS = SCREEN_RADIUS - EDGE, PANEL_PAD = 12,
    LIST_W = SCREEN_W - 2 * EDGE, CONTENT_H = SCREEN_H - HEADER - EDGE,
    FORM_HEIGHT = CONTENT_H,
    EDGE_SWIPE = 28,
    // Two DMA draw buffers of this height: the official 05_LVGL_WITH_RAM recipe.
    LCD_DRAW_ROWS = 80,
    PANEL_TRACK_W = LIST_W - 2 * PANEL_PAD,
    DETAIL_TRACK_H = 36,
    // Lamp card: slightly wider than the panels, iOS-like corners, a thin track on the bottom edge.
    CARD_EDGE = 2, CARD_LIST_W = SCREEN_W - 2 * CARD_EDGE, CARD_RADIUS = 16, CARD_H = 88,
    CARD_PAD = 12, SWITCH_W = 72, SWITCH_H = 44,
    CC_TRACK_W = 70, CC_TRACK_H = 150,
};

enum { SOUND_CIALLO, SOUND_CUSTOM, SOUND_OFF };
static atomic_uint boot_inputs;
static atomic_bool boot_dispatch_ready;

// One dark tint per card position so the list reads at a glance; text stays INK.
static const uint32_t card_tints[] = {
    0x2a171a, 0x2a2115, 0x1e2617, 0x152622, 0x16202b, 0x1e182b, 0x271529, 0x2a1521, 0x26221a, 0x1b2527,
};

typedef enum { DIRECT, RELAY, SYNCED } Route;
// LINK_CLOSING keeps the link up briefly so the final Ack reaches the phone before it closes.
typedef enum { LINK_NONE, LINK_SYNC, LINK_IMAGE, LINK_SOUND, LINK_CLOSING } LinkJob;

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
    uint8_t version, count, scope, idle_minutes, restore, route, saver_image, synced_count, shutdown_lights;
    uint16_t saver_seconds;
    char saver[32];
    Light lights[LIGHT_LIMIT];
    Light synced[LIGHT_LIMIT];
} Settings;

typedef struct {
    lv_obj_t *power;
    lv_obj_t *slider;
    lv_obj_t *name;
    lv_obj_t *model;
    bool dragging;   // finger is moving this card's slider
    bool moved;      // the current press already turned into a horizontal drag
    bool alternate;  // the bottom track edits kelvin instead of brightness
    lv_coord_t press_x;
    int start_value;
    uint32_t last_tap;
} Card;

typedef struct {
    const char *name;
    Link link;
    uint16_t min_kelvin, max_kelvin;
    bool color;
} AddProduct;

static const AddProduct gc_products[] = {
    {"GC150", GC, 2700, 6500, false}, {"GC60（单色温）", GC, 5600, 5600, false},
    {"GC60（双色温）", GC, 2700, 6500, false}, {"GC30", GC, 2700, 6500, false},
    {"GCA30C", GC, 2700, 6500, true}, {"其他 GC 灯具", GC, 2700, 6500, true},
};
static const AddProduct ltf_products[] = {
    {"Mi150 MODE1", LTF, 2700, 6500, false}, {"Mi150 MODE2", LYD, 2700, 6500, false},
    {"其他 LTF / LYD MODE1", LTF, 2700, 6500, true}, {"其他 LTF / LYD MODE2", LYD, 2500, 9900, true},
};
static const AddProduct elfin_products[] = {{"智能精灵广播灯", ELFIN, 2800, 6500, false}};
static const AddProduct sjty_products[] = {{"BSC / BF 系列", SJTY, 2700, 6500, false}};
static const AddProduct ulanzi_products[] = {{"优篮子 RGB 灯具", ULANZI, 2700, 6500, true}};
static const AddProduct yongnuo_products[] = {{"永诺 RGB 灯具", YONGNUO, 2700, 6500, true}};
static const AddProduct zhiyun_products[] = {
    {"MOLUS X100", ZHIYUN, 2700, 6500, false}, {"其他智云灯具", ZHIYUN, 2700, 6500, false},
};

static const struct {
    const char *name;
    const AddProduct *products;
    size_t count;
} add_brands[] = {
    {"影器", gc_products, sizeof(gc_products) / sizeof(*gc_products)},
    {"轻装时代", ltf_products, sizeof(ltf_products) / sizeof(*ltf_products)},
    {"智能精灵", elfin_products, 1}, {"BSC Link", sjty_products, 1},
    {"优篮子", ulanzi_products, 1}, {"永诺", yongnuo_products, 1},
    {"智云", zhiyun_products, sizeof(zhiyun_products) / sizeof(*zhiyun_products)},
};

static const uint16_t saver_choices[] = {15, 30, 60, 120, 300, 600, 0};
static Settings settings = {.version = 2, .restore = 1, .shutdown_lights = 1, .saver = "LightHub", .saver_seconds = 30};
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
static lv_obj_t *list, *saver_overlay, *camera_box;
static lv_obj_t *home_clock;
static lv_obj_t *add_panel, *hex_digits[6], *channel_roller, *group_roller;
static const AddProduct *scan_product;
static Light scan_results[LIGHT_LIMIT], selected_light;
static bool connect_requested;
static size_t add_brand_index;
static lv_obj_t *rec_label, *rec_ring;
static bool camera_connected, recording;
static int64_t rec_started;
static uint32_t revision[LIGHT_LIMIT];
static int64_t activity_us, edited_us;
static qmi8658_dev_t imu;
static char message[MAX_STATUS] = "点右上角 + 添加灯具。";
static i2c_master_dev_handle_t pmu, rtc;
static lv_obj_t *center_panel, *center_time, *center_date, *center_battery, *center_phone;
static lv_obj_t *center_bright_value, *center_volume_value;
static int64_t center_updated_us;
static bool center_open;
static int32_t center_y;
static lv_indev_read_cb_t read_touch;
static lv_obj_t *settings_panel;
static int32_t settings_x;
static lv_obj_t *detail_panel, *detail_name, *detail_meta, *detail_power, *detail_bright, *detail_bright_value;
typedef struct {
    lv_obj_t *slider;
    lv_coord_t start_x;
    int start_value;
    bool moved;
} HDrag;
static HDrag detail_drag;
static lv_obj_t *detail_kelvin, *detail_kelvin_value, *detail_hue, *detail_hue_value;
static size_t detail_index;
static bool detail_open;
static uint8_t sound_mode = SOUND_CIALLO;
static int audio_volume = 70;
static lv_indev_t *disp_indev;
static void (*page_back_fn)(void);

static void note(const char *text)
{
    snprintf(message, sizeof(message), "%s", text);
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
                        .restore = old.restore, .route = DIRECT, .shutdown_lights = 1, .saver_seconds = 30};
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
    uint8_t brightness, volume, mode;
    if (nvs_get_u8(store, "screen_pct", &brightness) == ESP_OK &&
        brightness >= DISPLAY_MIN && brightness <= DISPLAY_MAX) {
        display_brightness = brightness;
    }
    if (nvs_get_u8(store, "volume", &volume) == ESP_OK && volume <= 100) {
        audio_volume = volume;
    }
    if (nvs_get_u8(store, "sound_mode", &mode) == ESP_OK && mode <= SOUND_OFF) {
        sound_mode = mode;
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
        saved.idle_minutes > 30 || saved.restore > 1 || saved.shutdown_lights > 1 ||
        (saved.route != DIRECT && saved.route != SYNCED) ||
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
           nvs_set_u8(store, "volume", audio_volume) == ESP_OK &&
           nvs_set_u8(store, "sound_mode", sound_mode) == ESP_OK &&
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
static void show_control_center(lv_event_t *event);
static void show_add_brands_page(void);
static void show_brand_products(size_t brand);
static void back_to_brands(void);
static void close_settings_page(void);
static void show_add_brands(lv_event_t *event);
static void back_to_center(void);
static void move_settings(void *object, int32_t x);
static void settle_settings(bool open);
static void create_settings_panel(void);

/** Waits for the LVGL mutex instead of giving up: a failed 0 ms take used to race the render task. */
static void ui_lock(void)
{
    while (!bsp_display_lock(10)) {
    }
}

static void touch(void)
{
    activity_us = esp_timer_get_time();
    if (saver_overlay && !lv_obj_is_hidden(saver_overlay)) {
        lv_obj_set_hidden(saver_overlay, true);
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

typedef struct { int year, month, day, hour, minute; } Clock;
static bool read_clock(Clock *value);
static lv_timer_t *home_clock_timer;

static void update_home_clock(void)
{
    if (!home_clock) {
        return;
    }
    Clock clock;
    if (read_clock(&clock)) {
        char text[8];
        snprintf(text, sizeof(text), "%02d:%02d", clock.hour, clock.minute);
        lv_label_set_text(home_clock, text);
    } else {
        lv_label_set_text(home_clock, "--:--");
    }
}

static void home_clock_tick(lv_timer_t *timer)
{
    (void)timer;
    update_home_clock();
}

enum { RIGHT_INSET = 14 };

/** Actions box only — the home page shows no status text. */
static lv_obj_t *header_actions(lv_obj_t *screen, lv_coord_t actions_width)
{
    lv_obj_t *actions = plain_box(screen);
    lv_obj_set_size(actions, actions_width, 46);
    lv_obj_align(actions, LV_ALIGN_TOP_RIGHT, -RIGHT_INSET, 11);
    lv_obj_set_flex_flow(actions, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(actions, LV_FLEX_ALIGN_END, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_set_style_pad_column(actions, 6, 0);
    return actions;
}


static void show_camera(lv_event_t *event);

static void back_to_center(void)
{
    show_control_center(NULL);
}

static const char *link_name(Link link)
{
    static const char *names[LINK_COUNT] = {
        [GC] = "影器", [LTF] = "轻装时代", [LYD] = "轻装时代 MODE2", [PHONE_OTHER] = "手机转发",
        [ELFIN] = "智能精灵", [SJTY] = "BSC Link", [ULANZI] = "优篮子", [YONGNUO] = "永诺",
        [ZHIYUN] = "智云", [NANLINK] = "南光", [GODOX] = "神牛", [JINBEI] = "金贝",
        [LUMIN] = "印迹", [VILTROX] = "唯卓仕", [SIDUS] = "amaran",
    };
    return link < LINK_COUNT && names[link] ? names[link] : "灯";
}

// The model part of a lamp name: drops the relay prefix ("G "/"L ") and the address
// or MODE2 suffix older firmware stored in the name ("GC150 497001", "Mi150 CH03 A").
static void light_model(const Light *light, char *out, size_t size)
{
    if (light->model[0]) {
        snprintf(out, size, "%s", light->model);
        return;
    }
    const char *name = light->name;
    if (name[0] && name[1] == ' ' && (name[0] == 'G' || name[0] == 'L')) {
        name += 2;
    }
    snprintf(out, size, "%s", name);
    char *channel = strstr(out, " CH");
    if (channel && (light->link == LYD || light->link == LTF)) {
        *channel = '\0';
    }
    if (!strncmp(out, "LTF_MWRGB", 9) || !strncmp(out, "LYD_MWRGB", 9)) {
        snprintf(out, size, "轻装时代Mi150");
        return;
    }
    const size_t length = strlen(out);
    if (length > 7 && out[length - 7] == ' ') {
        bool hex = true;
        for (size_t i = length - 6; i < length && hex; i++) {
            hex = strchr("0123456789ABCDEFabcdef", out[i]) != NULL;
        }
        if (hex) {
            out[length - 7] = '\0';
        }
    }
}

/** Card title: the lamp's name, matching the app's card title. */
static void lamp_label(size_t index, char *out, size_t size)
{
    const Light *light = &lamps[index].light;
    snprintf(out, size, "%s", light->name[0] ? light->name : link_name(light->link));
}

/** Detail page subtitle: brand plus the address the card no longer shows. */
static void lamp_meta(size_t index, char *out, size_t size)
{
    const Light *light = &lamps[index].light;
    if (light->link == GC) {
        snprintf(out, size, "%s | 组 %u | %02X%02X%02X", link_name(light->link), light->group,
                 light->address[0], light->address[1], light->address[2]);
    } else if (light->link == LYD) {
        snprintf(out, size, "%s | CH%u %c", link_name(light->link), light->address[0], 'A' + light->group);
    } else {
        snprintf(out, size, "%s", link_name(light->link));
    }
}

static void detail_refresh(void);

/** Card row 2: model plus live value, or the send state while pending / failed. */
static void card_text(size_t index)
{
    Card *card = &cards[index];
    Lamp *lamp = &lamps[index];
    char model[NAME_SIZE], label[NAME_SIZE + 8], text[96];
    light_model(&lamp->light, model, sizeof(model));
    if (failure[index]) {
        snprintf(text, sizeof(text), "%s | 点开关重试", model);
    } else if (pending[index]) {
        snprintf(text, sizeof(text), "%s | 发送中", model);
    } else {
        snprintf(text, sizeof(text), "%s", model);
    }
    lv_label_set_text(card->model, text);
    lv_obj_set_style_text_color(card->model, lv_color_hex(failure[index] ? ACCENT : MUTED), 0);
    lamp_label(index, label, sizeof(label));
    lv_label_set_text(card->name, label);
}

static void card_update(size_t index)
{
    Card *card = &cards[index];
    if (card->power) {
        const Lamp *lamp = &lamps[index];
        lv_obj_set_state(card->power, LV_STATE_CHECKED, lamp->on);
        // Double-tap flips the track between brightness and colour temperature.
        const bool has_cct = lamp->light.min_kelvin < lamp->light.max_kelvin &&
                             (!phone_mode || (relay_caps[index] & 2u));
        if (card->alternate && !has_cct) {
            card->alternate = false;
        }
        if (card->alternate) {
            lv_slider_set_range(card->slider, lamp->light.min_kelvin, lamp->light.max_kelvin);
            lv_slider_set_value(card->slider, lamp->light.kelvin, LV_ANIM_OFF);
        } else {
            lv_slider_set_range(card->slider, BRIGHTNESS_MIN, 100);
            lv_slider_set_value(card->slider, lamp->light.brightness, LV_ANIM_OFF);
        }
        card_text(index);
    }
    if (detail_open && detail_index == index) {
        detail_refresh();
    }
}

static void toggle_lamp(size_t index)
{
    if (shutting_down) {
        return;
    }
    if (!failure[index]) {
        set_power(&lamps[index], !lamps[index].on);
    }
    queue_power(index);
    card_update(index);
}

static void toggle_light(lv_event_t *event)
{
    touch();
    toggle_lamp((uintptr_t)lv_event_get_user_data(event));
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

/** Writes a live slider position into the lamp and queues the matching frame. */
static void set_value_live(size_t index, Change change, int value)
{
    Lamp *lamp = &lamps[index];
    switch (change) {
    case TEMPERATURE:
        lamp->light.kelvin = clamp16((value + 50) / 100 * 100, lamp->light.min_kelvin, lamp->light.max_kelvin);
        break;
    case COLOR:
        lamp->light.hue = value;
        break;
    default:
        lamp->light.brightness = value;
        break;
    }
    if (lamp->on) {
        queue_change(index, change);
    } else if (phone_mode) {
        off_edits[index] |= 1u << change;
    }
    edited();
}

static void card_press(lv_event_t *event)
{
    touch();
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    lv_point_t point;
    lv_indev_get_point(lv_event_get_indev(event), &point);
    cards[index].press_x = point.x;
    cards[index].moved = false;
    cards[index].start_value = lv_slider_get_value(cards[index].slider);
}

/** Horizontal drag anywhere on the card moves its track relative to the finger start, iOS style. */
static void card_press_move(lv_event_t *event)
{
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    Card *card = &cards[index];
    if (shutting_down || !card->slider) {
        return;
    }
    lv_point_t point;
    lv_indev_get_point(lv_event_get_indev(event), &point);
    const lv_coord_t dx = point.x - card->press_x;
    if (!card->moved && (dx > -12 && dx < 12)) {
        return;
    }
    card->moved = true;
    card->dragging = true;
    touch();
    const int32_t low = lv_slider_get_min_value(card->slider);
    const int32_t span = lv_slider_get_max_value(card->slider) - low;
    const lv_coord_t width = lv_obj_get_width(card->slider);
    int32_t value = card->start_value;
    if (width > 0) {
        value += (int32_t)((int64_t)dx * span / width);
    }
    value = value < low ? low : value > low + span ? low + span : value;
    if (value == lv_slider_get_value(card->slider)) {
        return;
    }
    lv_slider_set_value(card->slider, value, LV_ANIM_OFF);
    set_value_live(index, card->alternate ? TEMPERATURE : BRIGHTNESS, value);
    card_text(index);
}

static void card_release(lv_event_t *event)
{
    cards[(uintptr_t)lv_event_get_user_data(event)].dragging = false;
}

static void open_detail(size_t index);

static void card_tap_timeout(lv_timer_t *timer)
{
    size_t index = (uintptr_t)lv_timer_get_user_data(timer);
    Card *card = &cards[index];
    if (card->last_tap) {
        card->last_tap = 0;
        if (!shutting_down) {
            open_detail(index);
        }
    }
}

static void card_click(lv_event_t *event)
{
    size_t index = (uintptr_t)lv_event_get_user_data(event);
    Card *card = &cards[index];
    if (card->moved) {
        return;
    }
    const uint32_t now = lv_tick_get();
    if (card->last_tap && now - card->last_tap < 350) {
        // Double tap: flip the bottom track between brightness and colour temperature.
        card->last_tap = 0;
        card->alternate = !card->alternate;
        card_update(index);
        return;
    }
    card->last_tap = now;
    lv_timer_t *timer = lv_timer_create(card_tap_timeout, 350, (void *)(uintptr_t)index);
    lv_timer_set_repeat_count(timer, 1);
}

/** iOS control-centre look: black track, white fill; an optional white knob for slider rows. */
static lv_obj_t *ios_slider(lv_obj_t *parent, lv_coord_t width, lv_coord_t height, lv_coord_t knob_pad)
{
    lv_obj_t *slider = lv_slider_create(parent);
    lv_obj_set_size(slider, width, height);
    const lv_coord_t radius = height / 2;
    lv_obj_set_style_radius(slider, radius, LV_PART_MAIN);
    lv_obj_set_style_radius(slider, radius, LV_PART_INDICATOR);
    lv_obj_set_style_bg_color(slider, lv_color_hex(0x000000), LV_PART_MAIN);
    lv_obj_set_style_bg_opa(slider, LV_OPA_COVER, LV_PART_MAIN);
    lv_obj_set_style_bg_color(slider, lv_color_hex(0xffffff), LV_PART_INDICATOR);
    lv_obj_set_style_bg_opa(slider, LV_OPA_COVER, LV_PART_INDICATOR);
    if (knob_pad >= 0) {
        lv_obj_set_style_pad_all(slider, knob_pad, LV_PART_KNOB);
        lv_obj_set_style_radius(slider, LV_RADIUS_CIRCLE, LV_PART_KNOB);
        lv_obj_set_style_bg_color(slider, lv_color_hex(0xffffff), LV_PART_KNOB);
        lv_obj_set_style_bg_opa(slider, LV_OPA_COVER, LV_PART_KNOB);
        lv_obj_set_style_border_color(slider, lv_color_hex(0x000000), LV_PART_KNOB);
        lv_obj_set_style_border_width(slider, 2, LV_PART_KNOB);
        lv_obj_set_style_shadow_color(slider, lv_color_hex(0x000000), LV_PART_KNOB);
        lv_obj_set_style_shadow_width(slider, 6, LV_PART_KNOB);
        lv_obj_set_style_shadow_opa(slider, LV_OPA_40, LV_PART_KNOB);
    } else {
        lv_obj_set_style_bg_opa(slider, LV_OPA_TRANSP, LV_PART_KNOB);
        lv_obj_set_style_outline_opa(slider, LV_OPA_TRANSP, LV_PART_KNOB);
    }
    // The card and the control centre drag the track themselves; the slider never jumps to the finger.
    lv_obj_set_clickable(slider, false);
    return slider;
}

static void make_card(size_t index)
{
    Lamp *lamp = &lamps[index];
    Card *card = &cards[index];
    void *key = (void *)(uintptr_t)index;
    lv_obj_t *object = lv_obj_create(list);
    lv_obj_set_size(object, lv_pct(100), CARD_H);
    lv_obj_set_scrollable(object, false);
    lv_obj_set_style_pad_all(object, CARD_PAD, 0);
    lv_obj_set_style_radius(object, CARD_RADIUS, 0);
    lv_obj_set_style_clip_corner(object, true, 0);
    lv_obj_set_style_bg_color(object, lv_color_hex(card_tints[index % (sizeof(card_tints) / sizeof(*card_tints))]), 0);
    lv_obj_set_style_border_width(object, 0, 0);

    card->name = caption(object, "", INK);
    lv_obj_set_width(card->name, CARD_LIST_W - 2 * CARD_PAD - SWITCH_W - 8);
    lv_label_set_long_mode(card->name, LV_LABEL_LONG_DOT);
    lv_obj_align(card->name, LV_ALIGN_TOP_LEFT, 0, 0);
    card->model = caption(object, "", MUTED);
    lv_obj_set_width(card->model, CARD_LIST_W - 2 * CARD_PAD - SWITCH_W - 8);
    lv_label_set_long_mode(card->model, LV_LABEL_LONG_DOT);
    lv_obj_align(card->model, LV_ALIGN_TOP_LEFT, 0, 26);

    lv_obj_add_event_cb(object, card_press, LV_EVENT_PRESSED, key);
    lv_obj_add_event_cb(object, card_press_move, LV_EVENT_PRESSING, key);
    lv_obj_add_event_cb(object, card_release, LV_EVENT_RELEASED, key);
    lv_obj_add_event_cb(object, card_release, LV_EVENT_PRESS_LOST, key);
    lv_obj_add_event_cb(object, card_click, LV_EVENT_SHORT_CLICKED, key);
    if (!phone_mode && (lamp->light.link == GC || lamp->light.link == ELFIN)) {
        lv_obj_add_event_cb(object, bind_light, LV_EVENT_LONG_PRESSED, key);
    }

    card->power = lv_switch_create(object);
    lv_obj_set_size(card->power, SWITCH_W, SWITCH_H);
    lv_obj_align(card->power, LV_ALIGN_RIGHT_MID, 0, -4);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(SWITCH_OFF), LV_PART_MAIN);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(ACCENT_FILL), LV_PART_INDICATOR | LV_STATE_CHECKED);
    lv_obj_set_style_bg_color(card->power, lv_color_hex(INK), LV_PART_KNOB);
    lv_obj_set_ext_click_area(card->power, 24);
    lv_obj_add_event_cb(card->power, toggle_light, LV_EVENT_VALUE_CHANGED, key);

    // Thin iOS track hugging the bottom edge: 6 px, full card width, no knob.
    card->slider = ios_slider(object, CARD_LIST_W, 6, -1);
    lv_obj_set_style_radius(card->slider, 0, LV_PART_MAIN);
    lv_obj_set_style_radius(card->slider, 0, LV_PART_INDICATOR);
    lv_obj_set_style_bg_color(card->slider, lv_color_hex(0x161618), LV_PART_MAIN);
    lv_obj_align(card->slider, LV_ALIGN_BOTTOM_MID, 0, CARD_PAD);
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
    radio_retry_mesh();
    for (size_t i = 0; i < lamp_count; i++) {
        if (in_scope(lamps[i].light.link, scope)) {
            set_power(&lamps[i], turn_on);
            queue_power(i);
            card_update(i);
        }
    }
}

/** Short press toggles every lamp in scope: any on → all off, all off → all on. */
static void boot_toggle(void)
{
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
    if (sound_mode != SOUND_OFF) {
        audio_play_boot(sound_mode == SOUND_CUSTOM);
    }
    ESP_LOGI("console", "BOOT key: %s", !have_lamps ? "empty" : any_on ? "off" : "on");
}

// Polled from its own task: LVGL timers only run while the render task owns the
// mutex, so a busy or stuck lock swallowed the press entirely.
static void boot_key_task(void *arg)
{
    TaskHandle_t dispatch_task = arg;
    const gpio_config_t input = {
        .pin_bit_mask = 1ULL << GPIO_NUM_0, .mode = GPIO_MODE_INPUT, .pull_up_en = GPIO_PULLUP_ENABLE,
    };
    if (gpio_config(&input) != ESP_OK) {
        ESP_LOGW("console", "BOOT key init failed");
        vTaskDelete(NULL);
        return;
    }
    ESP_LOGI("console", "BOOT key ready, level=%d", gpio_get_level(GPIO_NUM_0));
    bool sampled = false, stable = false;
    int64_t sampled_us = 0;
    while (true) {
        const bool pressed = gpio_get_level(GPIO_NUM_0) == 0;
        const int64_t now = esp_timer_get_time();
        if (pressed != sampled) {
            sampled = pressed;
            sampled_us = now;
        }
        if (pressed != stable && now - sampled_us >= 30000) {
            stable = pressed;
            if (pressed) {
                atomic_fetch_add(&boot_inputs, 1);
                ESP_LOGI("console", "BOOT input");
                if (boot_dispatch_ready) {
                    xTaskNotifyGive(dispatch_task);
                }
            }
        }
        vTaskDelay(pdMS_TO_TICKS(10));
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
        note(job == LINK_SYNC ? "正在读取手机灯库…"
             : job == LINK_SOUND ? "请在 App 的「我的」发送 BOOT 音效。"
                                 : "请在 App 的「我的」发送屏保图片。");
        return;
    }
    if (!link_job && !relay_set_active(true)) {
        note("无法开启手机连接，请重试。");
        return;
    }
    link_job = job;
    link_deadline = esp_timer_get_time() + (int64_t)LINK_SECONDS * 1000000;
    phone_ready = false;
    note(job == LINK_SYNC ? "等待 App 连接，连接后自动同步"
         : job == LINK_SOUND ? "等待 App 连接并发送 BOOT 音效"
                             : "等待 App 连接并发送图片");
}

static void request_scan(lv_event_t *event)
{
    (void)event;
    touch();
    if (route == SYNCED) {
        start_link(LINK_SYNC);
    } else if (route == DIRECT && !shutting_down) {
        if (!scan_requested && !connect_requested) {
            show_add_brands(NULL);
        }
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
    if (lv_obj_is_hidden(saver_overlay)) {
        lv_obj_move_foreground(saver_overlay);
    }
    lv_obj_set_hidden(saver_overlay, false);
}

static void reset_screen(void)
{
    list = NULL;
    home_clock = NULL;
    page_back_fn = NULL;
    saver_overlay = NULL;
    camera_box = NULL;
    add_panel = NULL;
    center_panel = NULL;
    center_time = NULL;
    center_open = false;
    settings_panel = NULL;
    detail_panel = NULL;
    detail_name = NULL;
    detail_meta = NULL;
    detail_power = NULL;
    detail_bright = NULL;
    detail_bright_value = NULL;
    detail_kelvin = NULL;
    detail_kelvin_value = NULL;
    detail_hue = NULL;
    detail_hue_value = NULL;
    detail_open = false;
    rec_label = NULL;
    memset(cards, 0, sizeof(cards));
    lv_obj_clean(lv_screen_active());
    touch();
}

static const char *empty_hint(void)
{
    return route == SYNCED ? "点右上角同步手机灯库" :
           route == RELAY  ? "等待手机连接" :
                             "点右上角 + 添加灯具";
}

static void show_home(void)
{
    reset_screen();
    lv_obj_t *screen = lv_screen_active();
    lv_obj_t *actions = header_actions(screen, 46);
    lv_obj_t *scan = button(actions, route == DIRECT ? LV_SYMBOL_PLUS : LV_SYMBOL_REFRESH, request_scan, NULL);
    home_clock = caption(screen, "", INK);
    lv_obj_set_style_text_font(home_clock, &lv_font_montserrat_24, 0);
    lv_obj_align(home_clock, LV_ALIGN_TOP_LEFT, 26, 14);
    if (!home_clock_timer) {
        home_clock_timer = lv_timer_create(home_clock_tick, 5000, NULL);
    }
    update_home_clock();
    lv_obj_set_size(scan, 46, 46);
    lv_obj_set_style_pad_all(scan, 0, 0);
    lv_obj_set_style_bg_color(scan, lv_color_hex(ACCENT_FILL), 0);
    lv_obj_set_style_text_color(scan, lv_color_hex(INK), 0);

    list = lv_obj_create(screen);
    lv_obj_set_size(list, CARD_LIST_W, CONTENT_H);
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
    if (shutting_down || route != DIRECT) {
        return;
    }
    const AddProduct *product = lv_event_get_user_data(event);
    Light light = {.link = product->link, .brightness = 50, .kelvin = 5600,
                   .min_kelvin = product->min_kelvin, .max_kelvin = product->max_kelvin,
                   .color_capable = product->color};
    // The card title is the model plus its ordinal; the address lives on the detail page.
    snprintf(light.name, sizeof(light.name), "%s", product->name);
    if (product->link == LYD) {
        light.address[0] = lv_roller_get_selected(channel_roller) + 1;
        light.group = lv_roller_get_selected(group_roller);
    } else {
        for (size_t i = 0; i < 3; i++) {
            light.address[i] = lv_roller_get_selected(hex_digits[2 * i]) << 4 |
                               lv_roller_get_selected(hex_digits[2 * i + 1]);
        }
        if (light.link == GC) {
            light.group = lv_roller_get_selected(group_roller) + 1;
        }
    }
    if (add_light(&light)) {
        note(light.link == ELFIN ? "已添加，长按卡片对码" : "已添加");
        show_home();
    } else {
        note("地址无效、重复或已满");
    }
}

static void close_settings_page(void)
{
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
    case 7:
        sound_mode = lv_dropdown_get_selected(target);
        if (sound_mode == SOUND_CUSTOM && !audio_custom_ready()) {
            note("还没有自定义音效，请从手机发送。");
        }
        break;
    case 8:
        settings.shutdown_lights = lv_obj_has_state(target, LV_STATE_CHECKED);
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

static int64_t shutdown_deadline;
static int shutdown_second = -1;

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
        if (settings.shutdown_lights) {
            for (size_t i = 0; i < lamp_count; i++) {
                set_power(&lamps[i], false);
                pending[i] = 0;
                queue_power(i);
            }
            note("正在关闭灯具，6 秒后关机…");
            shutdown_deadline = esp_timer_get_time() + 6 * 1000000;
        } else {
            note("正在关机…");
            shutdown_deadline = esp_timer_get_time();
        }
        shutdown_second = -1;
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

static bool write_clock(Clock value, int seconds)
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
    const uint8_t data[] = {0x04, to_bcd(seconds), to_bcd(value.minute), to_bcd(value.hour), to_bcd(value.day),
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

    const uint8_t status_reg = 0x00, charge_reg = 0x01, gauge_reg = 0xa4;
    uint8_t flags = 0, charge = 0, percent = 0;
    if (!pmu || i2c_master_transmit_receive(pmu, &status_reg, 1, &flags, 1, 20) != ESP_OK) {
        update_label(center_battery, "电量不可用");
    } else if (!(flags & 0x08)) {
        update_label(center_battery, flags & 0x20 ? "USB 供电" : "未接电池");
    } else if (i2c_master_transmit_receive(pmu, &gauge_reg, 1, &percent, 1, 20) != ESP_OK || percent > 100) {
        update_label(center_battery, "电量不可用");
    } else {
        // AXP2101 reports charging phase and battery current direction in separate fields.
        const bool external_power = (flags & 0x20) &&
            i2c_master_transmit_receive(pmu, &charge_reg, 1, &charge, 1, 20) == ESP_OK;
        const bool charging = external_power && ((charge >> 5) & 3u) == 1 && (charge & 7u) <= 3;
        const bool full = external_power && (charge & 7u) == 4;
        char text[32];
        if (charging) {
            snprintf(text, sizeof(text), "充电中 %u%%", (unsigned)percent);
        } else if (full) {
            snprintf(text, sizeof(text), "已充满 %u%%", (unsigned)percent);
        } else {
            snprintf(text, sizeof(text), LV_SYMBOL_BATTERY_FULL " %u%%", (unsigned)percent);
        }
        update_label(center_battery, text);
    }
    update_label(center_phone, relay_connected() ? "手机已连接" : "手机未连接");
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
    } else if (!write_clock(clock, 0)) {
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
    page_back_fn = back_to_center;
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

static HDrag cc_drag;

static void cc_drag_event(lv_event_t *event)
{
    lv_event_code_t code = lv_event_get_code(event);
    if (code != LV_EVENT_PRESSED && code != LV_EVENT_PRESSING) {
        return;
    }
    lv_obj_t *hit = lv_event_get_target(event);
    lv_obj_t *slider = lv_obj_get_child(hit, 0);
    if (!slider) {
        return;
    }
    const bool volume = (uintptr_t)lv_event_get_user_data(event) != 0;
    lv_point_t point;
    lv_indev_get_point(lv_event_get_indev(event), &point);
    if (code == LV_EVENT_PRESSED) {
        touch();
        cc_drag.slider = slider;
        cc_drag.start_x = point.x;
        cc_drag.start_value = lv_slider_get_value(slider);
        cc_drag.moved = false;
    } else if (code == LV_EVENT_PRESSING && cc_drag.slider == slider) {
        const lv_coord_t dx = point.x - cc_drag.start_x;
        if (!cc_drag.moved && (dx > -8 && dx < 8)) {
            return;
        }
        cc_drag.moved = true;
        touch();
        const int32_t low = lv_slider_get_min_value(slider);
        const int32_t span = lv_slider_get_max_value(slider) - low;
        const lv_coord_t width = lv_obj_get_width(slider);
        int32_t value = cc_drag.start_value;
        if (width > 0) {
            value += (int32_t)((int64_t)dx * span / width);
        }
        value = value < low ? low : value > low + span ? low + span : value;
        if (value == lv_slider_get_value(slider)) {
            return;
        }
        lv_slider_set_value(slider, value, LV_ANIM_OFF);
        if (volume) {
            audio_volume = value;
            audio_set_volume(value);
            lv_label_set_text_fmt(center_volume_value, "音量 %u%%", (unsigned)value);
        } else {
            display_brightness = value;
            bsp_display_brightness_set(value);
            lv_label_set_text_fmt(center_bright_value, "亮度 %u%%", (unsigned)value);
        }
        edited();
    }
}

static void center_bar(lv_obj_t *screen, lv_coord_t label_y, lv_coord_t bar_y, lv_obj_t **label, const char *title,
                       int value, int low, int high, uintptr_t data)
{
    char text[32];
    snprintf(text, sizeof(text), "%s %d%%", title, value);
    *label = caption(screen, text, INK);
    lv_obj_align(*label, LV_ALIGN_TOP_LEFT, 32, label_y);
    lv_obj_t *hit = plain_box(screen);
    lv_obj_set_size(hit, 320, 44);
    lv_obj_align(hit, LV_ALIGN_TOP_MID, 0, bar_y);
    lv_obj_t *slider = ios_slider(hit, 320, 36, -1);
    lv_obj_center(slider);
    lv_slider_set_range(slider, low, high);
    lv_slider_set_value(slider, value, LV_ANIM_OFF);
    lv_obj_add_event_cb(hit, cc_drag_event, LV_EVENT_ALL, (void *)data);
}

static void create_control_center(void)
{
    center_panel = plain_box(lv_screen_active());
    lv_obj_set_size(center_panel, SCREEN_W, SCREEN_H);
    lv_obj_set_style_radius(center_panel, 0, 0);
    lv_obj_set_style_bg_color(center_panel, lv_color_hex(0x08080a), 0);
    lv_obj_set_style_bg_opa(center_panel, LV_OPA_COVER, 0);
    center_y = -SCREEN_H;
    lv_obj_set_y(center_panel, center_y);
    lv_obj_t *screen = center_panel;
    center_time = caption(screen, "--:--", INK);
    lv_obj_align(center_time, LV_ALIGN_TOP_MID, 0, 26);
    lv_obj_set_style_text_font(center_time, &lv_font_montserrat_24, 0);
    lv_obj_set_style_transform_scale(center_time, 512, 0);
    lv_obj_set_style_transform_pivot_x(center_time, lv_pct(50), 0);
    lv_obj_set_style_transform_pivot_y(center_time, lv_pct(50), 0);
    lv_obj_t *date = button(screen, "", show_clock_settings, NULL);
    lv_obj_set_size(date, 218, 40);
    lv_obj_align(date, LV_ALIGN_TOP_MID, 0, 80);
    lv_obj_set_clickable(date, rtc != NULL);
    center_date = lv_obj_get_child(date, 0);
    center_battery = caption(screen, "电量 --", INK);
    center_phone = caption(screen, relay_connected() ? "手机已连接" : "手机未连接", MUTED);
    lv_obj_align(center_battery, LV_ALIGN_TOP_MID, -85, 136);
    lv_obj_align(center_phone, LV_ALIGN_TOP_MID, 85, 136);
    lv_obj_t *camera = button(screen, LV_SYMBOL_VIDEO "  相机控制", show_camera, NULL);
    lv_obj_set_size(camera, LIST_W - 16, 80);
    lv_obj_set_style_radius(camera, PANEL_RADIUS - PANEL_PAD, 0);
    lv_obj_set_style_bg_color(camera, lv_color_hex(ACCENT_SOFT), 0);
    lv_obj_set_style_text_color(camera, lv_color_hex(ACCENT), 0);
    lv_obj_align(camera, LV_ALIGN_TOP_MID, 0, 172);

    center_bar(screen, 280, 306, &center_bright_value, "亮度", display_brightness, DISPLAY_MIN, DISPLAY_MAX, 0);
    center_bar(screen, 358, 384, &center_volume_value, "音量", audio_volume, 0, 100, 1);
    center_updated_us = 0;
}

static void move_center(void *object, int32_t y)
{
    if (center_y != y) {
        center_y = y;
        lv_obj_set_y(object, y);
    }
}

static uint32_t slide_time(int32_t distance, int32_t travel)
{
    return 100 + 120 * abs(distance) / travel;
}

static void center_settled(lv_anim_t *anim)
{
    (void)anim;
    if (!center_open && center_panel) {
        lv_obj_set_hidden(center_panel, true);
    }
}

static void settle_center(bool open)
{
    center_open = open;
    lv_anim_t slide;
    lv_anim_init(&slide);
    lv_anim_set_var(&slide, center_panel);
    lv_anim_set_exec_cb(&slide, move_center);
    const int32_t end = open ? 0 : -SCREEN_H;
    lv_anim_set_values(&slide, center_y, end);
    lv_anim_set_duration(&slide, slide_time(end - center_y, SCREEN_H));
    lv_anim_set_path_cb(&slide, lv_anim_path_ease_out);
    lv_anim_set_completed_cb(&slide, center_settled);
    lv_anim_start(&slide);
}

static void show_control_center(lv_event_t *event)
{
    (void)event;
    if (shutting_down) {
        return;
    }
    show_home();
    create_control_center();
    center_open = true;
    move_center(center_panel, 0);
}

static void control_center_touch(lv_indev_t *input, lv_indev_data_t *data)
{
    static lv_point_t start;
    static bool pressing, dragging;
    // 1 = pull the control centre down, -1 = push it back up,
    // 2 = drag 我的 in from the right edge, 3 = drag it back out, 4 = left-edge back.
    static int direction, travel;
    read_touch(input, data);
    if (data->state != LV_INDEV_STATE_PRESSED) {
        if (dragging) {
            if (direction == 1 || direction == -1) {
                settle_center(travel >= 80 ? direction > 0 : direction < 0);
            } else if (direction == 2) {
                settle_settings(travel >= 80);
            } else if (direction == 3) {
                settle_settings(travel < 80);
            }
        }
        pressing = dragging = false;
        return;
    }
    if (!pressing) {
        pressing = true;
        start = data->point;
        direction = 0;
        travel = 0;
        if (!shutting_down && (!saver_overlay || lv_obj_is_hidden(saver_overlay))) {
            if (settings_panel) {
                direction = start.x <= EDGE_SWIPE ? 3 : 0;
            } else if (start.x <= EDGE_SWIPE && (center_open || page_back_fn)) {
                direction = 4;
            } else if (center_open) {
                direction = -1;
            } else if (list && start.x >= SCREEN_W - EDGE_SWIPE) {
                direction = 2;
            } else if (list && start.y <= 42) {
                direction = 1;
            }
        }
    }
    if (!direction) {
        return;
    }
    const int dx = data->point.x - start.x;
    const int dy = data->point.y - start.y;
    if (!dragging) {
        if (direction == 4) {
            if (abs(dy) > 14 && abs(dy) > abs(dx)) {
                direction = 0;
                return;
            }
            if (dx < 80) {
                return;
            }
            lv_indev_wait_release(input);
            touch();
            direction = 0;
            if (center_open) {
                settle_center(false);
            } else if (page_back_fn) {
                page_back_fn();
            }
            return;
        }
        if (direction >= 2) {
            const int horizontal = abs(direction == 2 ? -dx : dx);
            if (abs(dy) > 14 && abs(dy) > abs(dx)) {
                direction = 0;
                return;
            }
            if (horizontal < 10 || horizontal <= abs(dy)) {
                return;
            }
            if (direction == 2 && !settings_panel) {
                create_settings_panel();
            }
            lv_anim_delete(settings_panel, move_settings);
            lv_indev_wait_release(input);
            touch();
            dragging = true;
        } else {
            const int vertical = dy * direction;
            if (abs(dx) > 14 && abs(dx) > abs(vertical)) {
                direction = 0;
            }
            if (!direction || vertical < 10 || vertical <= abs(dx)) {
                return;
            }
            if (!center_panel) {
                create_control_center();
            }
            lv_anim_delete(center_panel, move_center);
            lv_obj_set_hidden(center_panel, false);
            lv_obj_move_foreground(center_panel);
            lv_indev_wait_release(input);
            touch();
            dragging = true;
        }
    }
    if (direction == 2 || direction == 3) {
        travel = LV_CLAMP(0, direction == 2 ? -dx : dx, SCREEN_W);
        move_settings(settings_panel, direction == 2 ? SCREEN_W - travel : travel);
    } else if (center_panel) {
        travel = LV_CLAMP(0, dy * direction, SCREEN_H);
        move_center(center_panel, direction > 0 ? travel - SCREEN_H : -travel);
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
    lv_obj_set_hidden(rec_ring, !recording);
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
    page_back_fn = back_to_center;
    lv_obj_t *screen = lv_screen_active();
    camera_box = page_panel(screen);
    lv_obj_set_scrollable(camera_box, false);
    fill_camera();
    lv_obj_align(button(screen, "返回控制中心", show_control_center, NULL), LV_ALIGN_BOTTOM_MID, 0, -15);
}


static void move_settings(void *object, int32_t x)
{
    if (settings_x != x) {
        settings_x = x;
        lv_obj_set_x(object, x);
    }
}

static void settings_close_done(void *arg)
{
    (void)arg;
    if (settings_panel) {
        lv_obj_delete(settings_panel);
        settings_panel = NULL;
    }
    show_home();
}

static void settings_closed(lv_anim_t *anim)
{
    (void)anim;
    // Delete after the animation has let go of the sliding page.
    lv_async_call(settings_close_done, NULL);
}

static void settle_settings(bool open)
{
    if (!settings_panel) {
        return;
    }
    lv_anim_t slide;
    lv_anim_init(&slide);
    lv_anim_set_var(&slide, settings_panel);
    lv_anim_set_exec_cb(&slide, move_settings);
    const int32_t end = open ? 0 : SCREEN_W;
    lv_anim_set_values(&slide, settings_x, end);
    lv_anim_set_duration(&slide, slide_time(end - settings_x, SCREEN_W));
    lv_anim_set_path_cb(&slide, lv_anim_path_ease_out);
    if (!open) {
        lv_anim_set_completed_cb(&slide, settings_closed);
    }
    lv_anim_start(&slide);
}


/** Builds the 我的 page as a full-screen panel that the right-edge swipe drags in. */
static void create_settings_panel(void)
{
    settings_panel = lv_obj_create(lv_screen_active());
    lv_obj_t *screen = settings_panel;
    lv_obj_set_size(screen, SCREEN_W, SCREEN_H);
    settings_x = SCREEN_W;
    lv_obj_set_pos(screen, SCREEN_W, 0);
    lv_obj_set_scrollable(screen, false);
    lv_obj_set_style_pad_all(screen, 0, 0);
    lv_obj_set_style_radius(screen, 0, 0);
    lv_obj_set_style_border_width(screen, 0, 0);
    lv_obj_set_style_bg_color(screen, lv_color_hex(BACKGROUND), 0);
    lv_obj_set_style_bg_opa(screen, LV_OPA_COVER, 0);
    lv_obj_t *off = button(header_actions(screen, 110), LV_SYMBOL_POWER " 关机", request_shutdown, NULL);
    lv_obj_set_style_text_color(off, lv_color_hex(ACCENT), 0);

    lv_obj_t *form = page_panel(screen);
    // Rows use the full card width so the dropdowns and buttons are easier to hit.
    lv_obj_set_width(form, CARD_LIST_W);
    lv_obj_set_flex_flow(form, LV_FLEX_FLOW_COLUMN);

    caption(form, "BOOT 键音效", ACCENT);
    dropdown(form, "Ciallo\n自定义\n关闭", sound_mode, 7);
    form_button(form, LV_SYMBOL_DOWNLOAD "  从手机接收音效", request_link, LINK_SOUND);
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
    lv_obj_t *shutdown_lights = lv_checkbox_create(form);
    lv_checkbox_set_text(shutdown_lights, "关机时同步关闭所有灯");
    if (settings.shutdown_lights) {
        lv_obj_add_state(shutdown_lights, LV_STATE_CHECKED);
    }
    lv_obj_add_event_cb(shutdown_lights, setting_change, LV_EVENT_VALUE_CHANGED, (void *)8);
}


static void detail_refresh(void)
{
    if (!detail_open || detail_index >= lamp_count) {
        return;
    }
    const Lamp *lamp = &lamps[detail_index];
    char label[NAME_SIZE + 8], meta[64];
    lamp_label(detail_index, label, sizeof(label));
    lamp_meta(detail_index, meta, sizeof(meta));
    lv_label_set_text(detail_name, label);
    lv_label_set_text(detail_meta, meta);
    lv_obj_set_state(detail_power, LV_STATE_CHECKED, lamp->on);
    lv_slider_set_value(detail_bright, lamp->light.brightness, LV_ANIM_OFF);
    lv_label_set_text_fmt(detail_bright_value, "%u%%", (unsigned)lamp->light.brightness);
    if (detail_kelvin) {
        lv_slider_set_value(detail_kelvin, lamp->light.kelvin, LV_ANIM_OFF);
        lv_label_set_text_fmt(detail_kelvin_value, "%u K", lamp->light.kelvin);
    }
    if (detail_hue) {
        lv_slider_set_value(detail_hue, lamp->light.hue, LV_ANIM_OFF);
        lv_label_set_text_fmt(detail_hue_value, "色相 %u°", lamp->light.hue);
    }
}

static lv_obj_t *detail_label(Change change)
{
    return change == TEMPERATURE ? detail_kelvin_value
           : change == COLOR     ? detail_hue_value
                                 : detail_bright_value;
}

static void detail_slider_changed(Change change, int value)
{
    set_value_live(detail_index, change, value);
    const Lamp *lamp = &lamps[detail_index];
    lv_obj_t *label = detail_label(change);
    if (!label) {
        return;
    }
    if (change == TEMPERATURE) {
        lv_label_set_text_fmt(label, "%u K", (unsigned)lamp->light.kelvin);
    } else if (change == COLOR) {
        lv_label_set_text_fmt(label, "色相 %u°", (unsigned)lamp->light.hue);
    } else {
        lv_label_set_text_fmt(label, "%u%%", (unsigned)lamp->light.brightness);
    }
}

/** Horizontal drag on a detail slider moves it relative to the finger, iOS style. */
static void detail_drag_event(lv_event_t *event)
{
    lv_event_code_t code = lv_event_get_code(event);
    if (code != LV_EVENT_PRESSED && code != LV_EVENT_PRESSING) {
        return;
    }
    lv_obj_t *hit = lv_event_get_target(event);
    lv_obj_t *slider = lv_obj_get_child(hit, 0);
    if (!slider || shutting_down) {
        return;
    }
    lv_point_t point;
    lv_indev_get_point(lv_event_get_indev(event), &point);
    const Change change = (Change)(uintptr_t)lv_event_get_user_data(event);
    if (code == LV_EVENT_PRESSED) {
        touch();
        detail_drag.slider = slider;
        detail_drag.start_x = point.x;
        detail_drag.start_value = lv_slider_get_value(slider);
        detail_drag.moved = false;
    } else if (code == LV_EVENT_PRESSING && detail_drag.slider == slider) {
        const lv_coord_t dx = point.x - detail_drag.start_x;
        if (!detail_drag.moved && (dx > -8 && dx < 8)) {
            return;
        }
        detail_drag.moved = true;
        touch();
        const int32_t low = lv_slider_get_min_value(slider);
        const int32_t span = lv_slider_get_max_value(slider) - low;
        const lv_coord_t width = lv_obj_get_width(slider);
        int32_t value = detail_drag.start_value;
        if (width > 0) {
            value += (int32_t)((int64_t)dx * span / width);
        }
        value = value < low ? low : value > low + span ? low + span : value;
        if (value == lv_slider_get_value(slider)) {
            return;
        }
        lv_slider_set_value(slider, value, LV_ANIM_OFF);
        detail_slider_changed(change, value);
    }
}

static void detail_power_event(lv_event_t *event)
{
    (void)event;
    touch();
    toggle_lamp(detail_index);
}

static void close_detail_page(void)
{
    if (!shutting_down) {
        detail_open = false;
        show_home();
    }
}

static uint16_t ramp_pixel(lv_color_t color, int x, int y)
{
    static const uint8_t bayer[4][4] = {
        {0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5},
    };
    const unsigned threshold = bayer[y & 3][x & 3] * 255;
    const unsigned red = (color.red * (31 * 16) + threshold) / (255 * 16);
    const unsigned green = (color.green * (63 * 16) + threshold) / (255 * 16);
    const unsigned blue = (color.blue * (31 * 16) + threshold) / (255 * 16);
    return red << 11 | green << 5 | blue;
}

static const lv_image_dsc_t *detail_ramp(Change change)
{
    static lv_image_dsc_t ramps[3];
    lv_image_dsc_t *ramp = &ramps[change == BRIGHTNESS ? 0 : change == TEMPERATURE ? 1 : 2];
    if (ramp->data) {
        return ramp;
    }
    const size_t bytes = PANEL_TRACK_W * DETAIL_TRACK_H * sizeof(uint16_t);
    uint16_t *pixels = heap_caps_malloc(bytes, MALLOC_CAP_SPIRAM | MALLOC_CAP_8BIT);
    if (!pixels) {
        return NULL;
    }
    const lv_color_t start = lv_color_hex(change == TEMPERATURE ? 0xf2a53b : 0x1c1c20);
    const lv_color_t end = lv_color_hex(change == TEMPERATURE ? 0xdde6f5 : 0xffffff);
    for (int x = 0; x < PANEL_TRACK_W; ++x) {
        const lv_color_t color = change == COLOR
            ? lv_color_hsv_to_rgb(x * 359 / (PANEL_TRACK_W - 1), 100, 100)
            : lv_color_mix(end, start, x * 255 / (PANEL_TRACK_W - 1));
        for (int y = 0; y < DETAIL_TRACK_H; ++y) {
            pixels[y * PANEL_TRACK_W + x] = ramp_pixel(color, x, y);
        }
    }
    *ramp = (lv_image_dsc_t){
        .header = {.magic = LV_IMAGE_HEADER_MAGIC, .cf = LV_COLOR_FORMAT_RGB565,
                   .w = PANEL_TRACK_W, .h = DETAIL_TRACK_H, .stride = PANEL_TRACK_W * sizeof(uint16_t)},
        .data = (const uint8_t *)pixels, .data_size = bytes,
    };
    return ramp;
}

static lv_obj_t *detail_track(lv_obj_t *parent, Change change)
{
    lv_obj_t *slider = lv_slider_create(parent);
    lv_obj_set_size(slider, PANEL_TRACK_W, DETAIL_TRACK_H);
    lv_obj_set_style_radius(slider, DETAIL_TRACK_H / 2, LV_PART_MAIN);
    lv_obj_set_style_bg_color(slider, lv_color_hex(TRACK), LV_PART_MAIN);
    lv_obj_set_style_bg_image_src(slider, detail_ramp(change), LV_PART_MAIN);
    lv_obj_set_style_bg_opa(slider, LV_OPA_TRANSP, LV_PART_INDICATOR);
    lv_obj_set_style_pad_hor(slider, -12, LV_PART_KNOB);
    lv_obj_set_style_transform_height(slider, 5, LV_PART_KNOB);
    lv_obj_set_style_radius(slider, LV_RADIUS_CIRCLE, LV_PART_KNOB);
    lv_obj_set_style_bg_color(slider, lv_color_hex(0xffffff), LV_PART_KNOB);
    lv_obj_set_style_bg_opa(slider, LV_OPA_COVER, LV_PART_KNOB);
    lv_obj_set_style_border_color(slider, lv_color_hex(0x000000), LV_PART_KNOB);
    lv_obj_set_style_border_width(slider, 2, LV_PART_KNOB);
    lv_obj_set_style_shadow_width(slider, 0, LV_PART_KNOB);
    lv_obj_set_clickable(slider, false);
    return slider;
}

static lv_obj_t *detail_slider_row(lv_obj_t *form, const char *title, lv_obj_t **value, Change change)
{
    lv_obj_t *row = plain_box(form);
    lv_obj_set_size(row, lv_pct(100), LV_SIZE_CONTENT);
    lv_obj_set_flex_flow(row, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(row, LV_FLEX_ALIGN_SPACE_BETWEEN, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    caption(row, title, MUTED);
    *value = caption(row, "", INK);
    lv_obj_t *hit = plain_box(form);
    lv_obj_set_size(hit, lv_pct(100), 46);
    lv_obj_t *slider = detail_track(hit, change);
    lv_obj_center(slider);
    lv_obj_add_event_cb(hit, detail_drag_event, LV_EVENT_ALL, (void *)(uintptr_t)change);
    return slider;
}

static void open_detail(size_t index)
{
    if (index >= lamp_count || shutting_down) {
        return;
    }
    touch();
    detail_index = index;
    reset_screen();
    page_back_fn = close_detail_page;
    lv_obj_t *screen = lv_screen_active();
    lv_obj_t *form = page_panel(screen);
    lv_obj_set_flex_flow(form, LV_FLEX_FLOW_COLUMN);
    detail_panel = form;

    detail_name = caption(form, "", INK);
    lv_obj_set_width(detail_name, lv_pct(100));
    lv_label_set_long_mode(detail_name, LV_LABEL_LONG_DOT);
    detail_meta = caption(form, "", MUTED);
    lv_obj_set_width(detail_meta, lv_pct(100));

    lv_obj_t *power_row = plain_box(form);
    lv_obj_set_size(power_row, lv_pct(100), LV_SIZE_CONTENT);
    lv_obj_set_flex_flow(power_row, LV_FLEX_FLOW_ROW);
    lv_obj_set_flex_align(power_row, LV_FLEX_ALIGN_SPACE_BETWEEN, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    caption(power_row, "电源", MUTED);
    detail_power = lv_switch_create(power_row);
    lv_obj_set_size(detail_power, 64, 40);
    lv_obj_set_style_bg_color(detail_power, lv_color_hex(SWITCH_OFF), LV_PART_MAIN);
    lv_obj_set_style_bg_color(detail_power, lv_color_hex(ACCENT_FILL), LV_PART_INDICATOR | LV_STATE_CHECKED);
    lv_obj_set_style_bg_color(detail_power, lv_color_hex(INK), LV_PART_KNOB);
    lv_obj_set_ext_click_area(detail_power, 6);
    lv_obj_add_event_cb(detail_power, detail_power_event, LV_EVENT_VALUE_CHANGED, NULL);

    const Lamp *lamp = &lamps[index];
    if (lamp->light.color_capable) {
        lv_obj_t *color = button(form, lamp->light.color ? "彩光" : "白光", change_color, (void *)(uintptr_t)index);
        lv_obj_set_width(color, lv_pct(100));
    }

    detail_bright = detail_slider_row(form, "亮度", &detail_bright_value, BRIGHTNESS);
    lv_slider_set_range(detail_bright, BRIGHTNESS_MIN, 100);
    const bool has_cct = lamp->light.min_kelvin < lamp->light.max_kelvin &&
                         (!phone_mode || (relay_caps[index] & 2u));
    if (has_cct) {
        detail_kelvin = detail_slider_row(form, "色温", &detail_kelvin_value, TEMPERATURE);
        lv_slider_set_range(detail_kelvin, lamp->light.min_kelvin, lamp->light.max_kelvin);
    }
    const bool has_hue = lamp->light.color_capable && (!phone_mode || (relay_caps[index] & 8u));
    if (has_hue) {
        detail_hue = detail_slider_row(form, "色相", &detail_hue_value, COLOR);
        lv_slider_set_range(detail_hue, 0, 359);
    }
    detail_open = true;
    detail_refresh();
}

static lv_obj_t *add_page(const char *title, void (*back)(void))
{
    reset_screen();
    page_back_fn = back;
    lv_obj_t *screen = lv_screen_active();
    lv_obj_t *form = page_panel(screen);
    lv_obj_set_flex_flow(form, LV_FLEX_FLOW_COLUMN);
    lv_obj_set_style_margin_left(caption(form, title, INK), 12, 0);
    return form;
}

static void choose_add_brand(lv_event_t *event);

static void choose_scan_result(lv_event_t *event)
{
    if (!shutting_down && !connect_requested) {
        selected_light = scan_results[(uintptr_t)lv_event_get_user_data(event)];
        connect_requested = true;
        touch();
        note("正在连接灯具…");
    }
}

static void choose_add_product(lv_event_t *event)
{
    if (shutting_down || scan_requested || connect_requested || route != DIRECT) {
        return;
    }
    const AddProduct *product = lv_event_get_user_data(event);
    lv_obj_t *form = add_page(product->name, back_to_brands);
    if (link_uses_gatt(product->link)) {
        add_panel = form;
        scan_product = product;
        scan_requested = true;
        note("正在搜索该品牌的灯具…");
        return;
    }
    if (product->link == LYD) {
        caption(form, "频道与组", MUTED);
        lv_obj_t *row = plain_box(form);
        lv_obj_set_size(row, lv_pct(100), LV_SIZE_CONTENT);
        lv_obj_set_flex_flow(row, LV_FLEX_FLOW_ROW);
        lv_obj_set_style_pad_column(row, 12, 0);
        channel_roller = clock_picker(row, 1, 100, 1, 96);
        group_roller = roller(row, "A\nB\nC\nD\nE\nF", 72);
    } else {
        caption(form, product->link == GC ? "六位灯地址与组" : "六位灯地址", MUTED);
        lv_obj_t *row = plain_box(form);
        lv_obj_set_size(row, lv_pct(100), LV_SIZE_CONTENT);
        lv_obj_set_flex_flow(row, LV_FLEX_FLOW_ROW);
        lv_obj_set_flex_align(row, LV_FLEX_ALIGN_SPACE_BETWEEN, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
        const uint8_t elfin_pid[] = {2, 0xe, 2, 0xa, 0, 0};
        for (size_t i = 0; i < 6; i++) {
            hex_digits[i] = roller(row, "0\n1\n2\n3\n4\n5\n6\n7\n8\n9\nA\nB\nC\nD\nE\nF", 48);
            if (product->link == ELFIN) {
                lv_roller_set_selected(hex_digits[i], elfin_pid[i], LV_ANIM_OFF);
            }
        }
        if (product->link == GC) {
            group_roller = roller(form, "1\n2\n3\n4\n5\n6\n7\n8", 72);
        }
    }
    form_button(form, "添加灯具", add_broadcast, (uintptr_t)product);
}

static void show_brand_products(size_t brand)
{
    add_brand_index = brand;
    lv_obj_t *form = add_page("选择产品型号", show_add_brands_page);
    for (size_t i = 0; i < add_brands[add_brand_index].count; ++i) {
        const AddProduct *product = &add_brands[add_brand_index].products[i];
        form_button(form, product->name, choose_add_product, (uintptr_t)product);
    }
}

static void choose_add_brand(lv_event_t *event)
{
    show_brand_products((uintptr_t)lv_event_get_user_data(event));
}

static void back_to_brands(void)
{
    show_brand_products(add_brand_index);
}

static void show_add_brands_page(void)
{
    lv_obj_t *form = add_page("选择品牌", close_settings_page);
    for (size_t i = 0; i < sizeof(add_brands) / sizeof(*add_brands); ++i) {
        form_button(form, add_brands[i].name, choose_add_brand, i);
    }
}

static void show_add_brands(lv_event_t *event)
{
    (void)event;
    show_add_brands_page();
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
    const AddProduct *product = scan_product;
    const int found = radio_scan(product->link, scan_results, LIGHT_LIMIT);
    ui_lock();
    scan_requested = false;
    if (!add_panel) {
        bsp_display_unlock();
        return;
    }
    unsigned options = 0;
    for (int i = 0; i < found; i++) {
        Light *light = &scan_results[i];
        if (product == &zhiyun_products[0] && !light->group) {
            continue;
        }
        light->min_kelvin = product->min_kelvin;
        light->max_kelvin = product->max_kelvin;
        light->color_capable = product->color;
        form_button(add_panel, light->name, choose_scan_result, i);
        options++;
    }
    form_button(add_panel, "重新搜索", choose_add_product, (uintptr_t)product);
    note(found < 0 ? "扫描失败" : options ? "请选择要连接的灯具" : "未找到对应灯具");
    bsp_display_unlock();
}

static void connect_selected_light(void)
{
    const bool connected = radio_connect(&selected_light);
    ui_lock();
    connect_requested = false;
    if (connected && add_light(&selected_light)) {
        note("已添加灯具");
        show_home();
    } else {
        note(connected ? "灯具重复或列表已满" : "连接失败，可点灯具重试");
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
    if (list && !settings_panel) {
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
        char brand[16], address[24], name[NAME_SIZE], model[NAME_SIZE];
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
             take_text(message, &cursor, model, sizeof(model)) &&
             light_from_phone(&light, brand, caps, min, max, address, channel, group, name);
        if (ok) {
            snprintf(light.model, sizeof(light.model), "%s", model);
        }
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

static uint32_t sound_size, sound_received;

static void read_sound_message(const RelayMessage *message)
{
    const uint8_t *data = message->data;
    bool ok = false;
    if (message->type == 0x0e && message->size == 4) {
        sound_size = le32(data);
        sound_received = 0;
        ok = audio_store_begin(sound_size);
        note(ok ? "正在接收 BOOT 音效…" : "音效太大，请换一个短一点的。");
    } else if (message->type == 0x0f && message->size > 4) {
        ok = sound_size && audio_store_chunk(le32(data), data + 4, message->size - 4u);
        if (ok) {
            const unsigned before = sound_received * 10 / sound_size;
            sound_received += message->size - 4u;
            if (sound_received * 10 / sound_size != before) {
                char text[MAX_STATUS];
                snprintf(text, sizeof(text), "正在接收 BOOT 音效 %u%%", (unsigned)(sound_received * 100 / sound_size));
                note(text);
            }
        }
    } else if (message->type == 0x10 && message->size == 4) {
        ok = sound_size && audio_store_finish(le32(data));
        sound_size = 0;
        if (ok) {
            sound_mode = SOUND_CUSTOM;
            edited();
            if (link_job == LINK_SOUND) {
                link_job = LINK_CLOSING;
                link_deadline = esp_timer_get_time() + 1000000;
            }
        }
        note(ok ? "BOOT 音效已更新。" : "音效校验失败，请重新发送。");
    } else {
        return;
    }
    const uint8_t ack[] = {message->seq, ok ? 0 : 4};
    relay_send(6, ++relay_seq, ack, sizeof(ack));
}

static void read_phone_message(const RelayMessage *message)
{
    const uint8_t *data = message->data;
    if (message->type == 0x0d && message->size == 7 && data[6] < 60) {
        const Clock clock = {le16(data), data[2], data[3], data[4], data[5]};
        if (valid_clock(clock) && write_clock(clock, data[6])) {
            ESP_LOGI("console", "clock synchronized from phone");
            if (center_panel && !lv_obj_is_hidden(center_panel)) {
                refresh_control_center();
            }
        }
    } else if (phone_mode && message->type == 6 && message->size == 2) {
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
    } else if (message->type >= 0x0e && message->type <= 0x10) {
        read_sound_message(message);
    } else if (phone_mode && message->type == 3 && message->size >= 1 && data[0] <= LIGHT_LIMIT) {
        size_t cursor = 1;
        for (size_t i = 0; i < data[0]; i++) {
            if (cursor + 8 > message->size || cursor + 8 + data[cursor + 7] > message->size) {
                return;
            }
            const size_t after = cursor + 8 + data[cursor + 7];
            if (after >= message->size || after + 1 + data[after] > message->size) {
                return;
            }
            cursor = after + 1 + data[after];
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
            // The G/L prefix only marks the brand to the phone relay; the card shows the plain name.
            const unsigned skip = len >= 2 && (label[0] == 'G' || label[0] == 'L') && label[1] == ' ' ? 2u : 0u;
            copy_text(light->name, sizeof(light->name), label + skip, len - skip);
            cursor += 8 + len;
            const unsigned model_length = cursor < message->size ? data[cursor] : 0;
            if (cursor + 1 + model_length <= message->size) {
                copy_text(light->model, sizeof(light->model), data + cursor + 1, model_length);
            }
            cursor += 1 + model_length;
        }
        note("手机转发已连接。");
        if (list && !settings_panel) {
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
            note(link_job == LINK_SYNC ? "正在读取手机灯库…"
             : link_job == LINK_SOUND ? "手机已连接，请在 App 发送 BOOT 音效。"
                                      : "手机已连接，请在 App 发送屏保图片。");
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
            if (list && !settings_panel) {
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
        ui_lock();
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
    connect_requested = false;
    asleep = false;
    memset(pending, 0, sizeof(pending));
    memset(failure, 0, sizeof(failure));
    if (!settings_panel) {
        show_home();
    }
}

static size_t next_pending_lamp(void)
{
    size_t first = lamp_count;
    for (size_t i = 0; i < lamp_count; ++i) {
        if (pending[i] & (1u << POWER)) {
            return i;
        }
        if (pending[i] && first == lamp_count) {
            first = i;
        }
    }
    return first;
}

static bool do_one_change(void)
{
    const size_t index = next_pending_lamp();
    if (index == lamp_count) {
        return false;
    }
    const unsigned mask = pending[index];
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
    ui_lock();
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
    ui_lock();
    lv_label_set_text(label, stage);
    lv_bar_set_value(bar, percent, LV_ANIM_ON);
    bsp_display_unlock();
    ESP_LOGI("console", "boot progress=%d%%", percent);
    // Let the display task render each transition even when initialization is fast.
    vTaskDelay(pdMS_TO_TICKS(220));
}

/** CO5300 wants even window coordinates; keep partial updates on the same 2 px grid. */
static void rounder_cb(lv_area_t *area)
{
    area->x1 = (area->x1 >> 1) << 1;
    area->y1 = (area->y1 >> 1) << 1;
    area->x2 = ((area->x2 >> 1) << 1) | 1;
    area->y2 = ((area->y2 >> 1) << 1) | 1;
}

static esp_timer_handle_t frame_wake;
static TaskHandle_t frame_task;
static int64_t next_frame_us;
enum { FRAME_PERIOD_US = 16667 };

static uint32_t display_tick_ms(void)
{
    return esp_timer_get_time() / 1000;
}

static void wake_display(void *arg)
{
    (void)arg;
    xTaskNotifyGive(frame_task);
}

static void schedule_frame(void)
{
    if (!esp_timer_is_active(frame_wake)) {
        const int64_t wait_us = next_frame_us - esp_timer_get_time();
        esp_timer_start_once(frame_wake, wait_us > 100 ? wait_us : 100);
    }
}

static void request_display_frame(lv_event_t *event)
{
    (void)event;
    schedule_frame();
}

static void draw_frames(void *arg)
{
    (void)arg;
    while (true) {
        ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
        ui_lock();
        const int64_t start = esp_timer_get_time();
        if (start < next_frame_us) {
            schedule_frame();
        } else {
            // Absorb small delays on the next frame instead of shifting every deadline.
            if (start - next_frame_us >= FRAME_PERIOD_US) {
                next_frame_us = start;
            }
            next_frame_us += FRAME_PERIOD_US;
            // All LVGL work still shares the port mutex; its task owns input and ordinary timers.
            lv_anim_refr_now();
            lv_display_refr_timer(NULL);
            if (lv_anim_count_running()) {
                schedule_frame();
            }
        }
        bsp_display_unlock();
        taskYIELD();
    }
}

static void enable_frame_pacing(lv_display_t *display)
{
    const esp_timer_create_args_t timer = {.callback = wake_display, .name = "ui_frames"};
    if (esp_timer_create(&timer, &frame_wake) != ESP_OK) {
        return;
    }
    if (xTaskCreatePinnedToCore(draw_frames, "ui_frames", 7168, NULL, 4, &frame_task, 1) != pdPASS) {
        esp_timer_delete(frame_wake);
        return;
    }
    lv_display_delete_refr_timer(display);
    lv_display_add_event_cb(display, request_display_frame, LV_EVENT_REFR_REQUEST, NULL);
    schedule_frame();
    ESP_LOGI("console", "display cadence 60 Hz, render core 1");
}

/**
 * Display bring-up follows Waveshare's 05_LVGL_WITH_RAM: two DMA draw buffers.
 * The BSP default is one small non-DMA buffer, which renders and tears far worse.
 */
static lv_display_t *start_display(void)
{
    lvgl_port_cfg_t port_cfg = ESP_LVGL_PORT_INIT_CONFIG();
    port_cfg.task_affinity = 1; // NimBLE and the console dispatcher run on core 0.
    if (lvgl_port_init(&port_cfg) != ESP_OK) {
        return NULL;
    }
    esp_lcd_panel_handle_t panel = NULL;
    esp_lcd_panel_io_handle_t io = NULL;
    bsp_display_config_t bsp_cfg = {0};
    if (bsp_display_new(&bsp_cfg, &panel, &io) != ESP_OK) {
        return NULL;
    }
    const lvgl_port_display_cfg_t disp_cfg = {
        .io_handle = io,
        .panel_handle = panel,
        .buffer_size = SCREEN_W * LCD_DRAW_ROWS,
        .double_buffer = true,
        .hres = SCREEN_W,
        .vres = SCREEN_H,
        .monochrome = false,
        .rotation = {.swap_xy = false, .mirror_x = false, .mirror_y = false},
        .rounder_cb = rounder_cb,
        // Render directly in the panel byte order, avoiding a pass over each DMA strip.
        .color_format = LV_COLOR_FORMAT_RGB565_SWAPPED,
        .flags = {.buff_dma = true},
    };
    lv_display_t *display = lvgl_port_add_disp(&disp_cfg);
    if (!display) {
        return NULL;
    }
    esp_lcd_touch_handle_t touch = NULL;
    if (bsp_touch_new(NULL, &touch) == ESP_OK) {
        const lvgl_port_touch_cfg_t touch_cfg = {.disp = display, .handle = touch};
        disp_indev = lvgl_port_add_touch(&touch_cfg);
    }
    bsp_display_brightness_init();
    return display;
}

static bool install_corner_masks(void)
{
    static lv_image_dsc_t masks[4];
    const size_t pixels = SCREEN_RADIUS * SCREEN_RADIUS;
    uint8_t *alpha = heap_caps_malloc(4 * pixels, MALLOC_CAP_SPIRAM | MALLOC_CAP_8BIT);
    if (!alpha) {
        return false;
    }
    static const lv_align_t corners[] = {
        LV_ALIGN_TOP_LEFT, LV_ALIGN_TOP_RIGHT, LV_ALIGN_BOTTOM_LEFT, LV_ALIGN_BOTTOM_RIGHT,
    };
    const int radius = SCREEN_RADIUS * 2;
    const int inner = (radius - 1) * (radius - 1);
    const int transition = (radius + 1) * (radius + 1) - inner;
    for (unsigned corner = 0; corner < 4; ++corner) {
        uint8_t *tile = alpha + corner * pixels;
        for (int y = 0; y < SCREEN_RADIUS; ++y) {
            const int dy = (corner & 2) ? 2 * y + 1 : radius - 2 * y - 1;
            for (int x = 0; x < SCREEN_RADIUS; ++x) {
                const int dx = (corner & 1) ? 2 * x + 1 : radius - 2 * x - 1;
                tile[y * SCREEN_RADIUS + x] = LV_CLAMP(0, (dx * dx + dy * dy - inner) * 255 / transition, 255);
            }
        }
        masks[corner] = (lv_image_dsc_t){
            .header = {.magic = LV_IMAGE_HEADER_MAGIC, .cf = LV_COLOR_FORMAT_A8,
                       .w = SCREEN_RADIUS, .h = SCREEN_RADIUS, .stride = SCREEN_RADIUS},
            .data = tile, .data_size = pixels,
        };
        lv_obj_t *mask = lv_image_create(lv_layer_top());
        lv_image_set_src(mask, &masks[corner]);
        lv_obj_set_style_image_recolor(mask, lv_color_black(), 0);
        lv_obj_set_style_image_recolor_opa(mask, LV_OPA_COVER, 0);
        lv_obj_set_clickable(mask, false);
        lv_obj_align(mask, corners[corner], 0, 0);
    }
    return true;
}

void app_main(void)
{
    lv_display_t *display = start_display();
    if (!display) {
        ESP_LOGE("console", "AMOLED initialization failed");
        return;
    }
    if (xTaskCreate(boot_key_task, "boot_key", 3072, xTaskGetCurrentTaskHandle(), 3, NULL) != pdPASS) {
        ESP_LOGW("console", "BOOT key task failed");
    }
    bsp_display_brightness_set(display_brightness);
    ui_lock();
    lv_tick_set_cb(display_tick_ms);
    enable_frame_pacing(display);
    lv_display_set_theme(display, lv_theme_default_init(display, lv_color_hex(ACCENT_FILL),
                         lv_color_hex(ACCENT_FILL), true, &ui_body_font));
    lv_obj_t *screen = lv_screen_active();
    lv_obj_set_style_bg_color(lv_layer_bottom(), lv_color_black(), 0);
    lv_obj_set_style_bg_opa(lv_layer_bottom(), LV_OPA_COVER, 0);
    lv_obj_set_style_bg_color(screen, lv_color_hex(BACKGROUND), 0);
    if (!install_corner_masks()) {
        lv_obj_set_style_radius(screen, SCREEN_RADIUS, 0);
        lv_obj_set_style_clip_corner(screen, true, 0);
    }
    lv_obj_set_style_text_font(screen, &ui_body_font, 0);
    lv_obj_set_style_text_color(screen, lv_color_hex(INK), 0);
    lv_obj_set_scrollable(screen, false);
    lv_obj_set_clickable(screen, true);

    lv_obj_t *logo = lv_image_create(screen);
    lv_image_set_src(logo, &boot_logo);
    lv_obj_align(logo, LV_ALIGN_CENTER, 0, -148);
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
    ui_lock();
    bsp_display_brightness_set(display_brightness);
    bsp_display_unlock();
    boot_progress(bar, stage, 38, "正在初始化硬件");
    init_motion_and_power();
    if (!audio_init()) {
        ESP_LOGW("console", "sound unavailable");
    }
    audio_set_volume(audio_volume);
    boot_progress(bar, stage, 68, "正在启动蓝牙");
    const bool bluetooth_started = radio_start();
    boot_progress(bar, stage, 100, bluetooth_started ? "启动完成" : "蓝牙启动失败");

    ui_lock();
    if (requested_route != route && (requested_route != RELAY || radio_ready())) {
        switch_route();
    } else {
        show_home();
    }
    if (!bluetooth_started) {
        note("蓝牙启动失败。");
    }
    lv_indev_t *input = disp_indev;
    if (input) {
        read_touch = lv_indev_get_read_cb(input);
        if (read_touch) {
            lv_indev_set_read_cb(input, control_center_touch);
        }
    }
    bsp_display_unlock();
    boot_dispatch_ready = true;
    ESP_LOGI("console", "ready route=%d lamps=%u synced=%u saver=%us display=%u%%",
             route, (unsigned)lamp_count, (unsigned)kept_count[1], settings.saver_seconds,
             (unsigned)display_brightness);

    while (true) {
        ui_lock();
        if (radio_ready()) {
            if (requested_route != route && !shutting_down && atomic_load(&boot_inputs)) {
                switch_route();
            }
            for (unsigned presses = atomic_exchange(&boot_inputs, 0); presses && !shutting_down; --presses) {
                boot_toggle();
            }
        }
        if ((phone_mode || link_job) && !shutting_down) {
            poll_link();
        }
        if (!shutting_down) {
            motion_and_saver();
            if (center_panel && center_open && center_y == 0 &&
                (!saver_overlay || lv_obj_is_hidden(saver_overlay)) &&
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
            taskYIELD();
            continue;
        }
        if (!shutting_down && requested_route != route && (requested_route != RELAY || radio_ready())) {
            switch_route();
        }
        if (shutting_down) {
            const int64_t remaining = shutdown_deadline - esp_timer_get_time();
            if (remaining > 0) {
                const int seconds = (int)((remaining + 999999) / 1000000);
                if (seconds != shutdown_second) {
                    shutdown_second = seconds;
                    char text[MAX_STATUS];
                    snprintf(text, sizeof(text), "正在关闭灯具 · %d 秒后关机", seconds);
                    note(text);
                }
            } else {
                bool ok = true;
                if (settings.shutdown_lights) {
                    for (size_t i = 0; i < lamp_count; i++) {
                        ok &= !failure[i];
                    }
                }
                if (ok && save_settings() && power_down()) {
                    bsp_display_unlock();
                    vTaskDelay(pdMS_TO_TICKS(1000));
                    ui_lock();
                } else {
                    note(settings.shutdown_lights ? "关机未完成，请检查灯具后重试。" : "关机未完成，请重试。");
                    shutting_down = false;
                }
            }
        }
        bool scan = scan_requested && route == DIRECT;
        bool connect = connect_requested && route == DIRECT;
        uintptr_t camera = camera_job;
        bsp_display_unlock();
        if (camera) {
            bool ok = camera <= 2 ? radio_camera_connect(camera == 1) : radio_camera_trigger(camera == 4);
            ui_lock();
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
        } else if (connect) {
            connect_selected_light();
        }
        ulTaskNotifyTake(pdTRUE, pdMS_TO_TICKS(25));
    }
}
