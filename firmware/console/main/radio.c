#include "radio.h"
#include "relay.h"
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "host/ble_gap.h"
#include "host/ble_gatt.h"
#include "host/ble_hs.h"
#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "esp_log.h"
#include "esp_random.h"
#include "nvs.h"
#include "os/os_mbuf.h"
#include <stdatomic.h>

void ble_store_config_init(void);

enum { MAX_SESSIONS = 4 };

typedef struct {
    ble_addr_t peer;
    uint16_t conn;
    uint16_t write;
} Session;

typedef struct {
    int status;
    uint16_t first;
    uint16_t last;
} Result;

static QueueHandle_t scanning, completed;
static Session sessions[MAX_SESSIONS];
static uint8_t own_type, sequence;
static atomic_bool ready;
static QueueHandle_t camera_peers, camera_stages;
static uint16_t camera_conn = BLE_HS_CONN_HANDLE_NONE;
static uint16_t camera_control;
static atomic_uint camera_pair_handle;
static atomic_uint camera_indication_conn = BLE_HS_CONN_HANDLE_NONE;
static atomic_uint camera_search_id;

// Nikon uses a common 128-bit base for the service and its ML-L7 characteristics.
#define NIKON_UUID(lo, hi) BLE_UUID128_INIT(0x61, 0x55, 0xbd, 0xb9, 0xc7, 0x6d, 0x62, 0x8d, \
                                            0x55, 0x42, 0xd4, 0x3d, lo, hi, 0, 0)
static const ble_uuid128_t nikon_service = NIKON_UUID(0, 0xde);
static const ble_uuid128_t nikon_pair = NIKON_UUID(0x87, 0x20);
static const ble_uuid128_t nikon_status = NIKON_UUID(0x84, 0x20);
static const ble_uuid128_t nikon_control = NIKON_UUID(0x83, 0x20);

static void on_sync(void)
{
    ready = ble_hs_id_infer_auto(0, &own_type) == 0;
}

static void on_reset(int reason)
{
    ready = false;
    ESP_LOGW("radio", "BLE host reset: %d", reason);
}

static void run_host(void *arg)
{
    (void)arg;
    nimble_port_run();
    nimble_port_freertos_deinit();
}

bool radio_start(void)
{
    scanning = xQueueCreate(24, sizeof(Light));
    completed = xQueueCreate(6, sizeof(Result));
    camera_peers = xQueueCreate(4, sizeof(ble_addr_t));
    camera_stages = xQueueCreate(4, 17);
    if (!scanning || !completed || !camera_peers || !camera_stages ||
        nimble_port_init() != ESP_OK) {
        return false;
    }
    ble_hs_cfg.sm_io_cap = BLE_HS_IO_DISPLAY_ONLY;
    ble_hs_cfg.sm_bonding = 1;
    ble_hs_cfg.sm_mitm = 1;
    ble_hs_cfg.sm_sc = 1;
    ble_hs_cfg.sm_our_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;
    ble_hs_cfg.sm_their_key_dist = BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID;
    ble_store_config_init();
    if (!relay_register()) {
        return false;
    }
    ble_hs_cfg.sync_cb = on_sync;
    ble_hs_cfg.reset_cb = on_reset;
    nimble_port_freertos_init(run_host);
    return true;
}

bool radio_ready(void)
{
    return ready;
}

static void report(int status, uint16_t first, uint16_t last)
{
    Result result = {status, first, last};
    xQueueSend(completed, &result, 0);
}

static int gap_event(struct ble_gap_event *event, void *arg)
{
    if (event->type == BLE_GAP_EVENT_CONNECT) {
        report(event->connect.status, event->connect.conn_handle, 0);
    }
    if (event->type == BLE_GAP_EVENT_NOTIFY_RX &&
        event->notify_rx.conn_handle == camera_indication_conn &&
        event->notify_rx.attr_handle == camera_pair_handle) {
        uint8_t stage[17];
        if (OS_MBUF_PKTLEN(event->notify_rx.om) == sizeof(stage) &&
            os_mbuf_copydata(event->notify_rx.om, 0, sizeof(stage), stage) == 0) {
            xQueueSend(camera_stages, stage, 0);
        }
    }
    if (event->type != BLE_GAP_EVENT_DISC) {
        return 0;
    }
    struct ble_hs_adv_fields fields;
    if (ble_hs_adv_parse_fields(&fields, event->disc.data, event->disc.length_data)) {
        return 0;
    }
    if (arg) {
        const uint32_t wanted = camera_search_id;
        for (size_t i = 0; i < fields.num_uuids128; i++) {
            if (ble_uuid_cmp(&fields.uuids128[i].u, &nikon_service.u)) {
                continue;
            }
            uint32_t advertised_id = 0;
            if (fields.mfg_data_len >= 6 && fields.mfg_data[0] == 0x99 && fields.mfg_data[1] == 0x03) {
                memcpy(&advertised_id, fields.mfg_data + 2, sizeof(advertised_id));
            }
            if ((!wanted && !fields.mfg_data_len) || (wanted && wanted == advertised_id)) {
                xQueueSend(camera_peers, &event->disc.addr, 0);
            }
            break;
        }
        return 0;
    }
    if (!fields.name || fields.name_len < 9 ||
        (memcmp(fields.name, "LTF_MWRGB", 9) && memcmp(fields.name, "LYD_MWRGB", 9))) {
        return 0;
    }
    Light result = {.link = LTF, .brightness = 50, .kelvin = 5600,
                    .address_type = event->disc.addr.type};
    for (size_t i = 0; i < fields.name_len && i < NAME_SIZE - 1; i++) {
        result.name[i] = fields.name[i] >= 32 && fields.name[i] <= 126 ? fields.name[i] : '?';
    }
    memcpy(result.address, event->disc.addr.val, sizeof(result.address));
    xQueueSend(scanning, &result, 0);
    return 0;
}

int radio_scan(Light results[], size_t capacity)
{
    struct ble_gap_disc_params params = {.filter_duplicates = 1};
    xQueueReset(scanning);
    if (!ready || ble_gap_disc(own_type, 5000, &params, gap_event, NULL)) {
        return -1;
    }
    size_t count = 0;
    TickType_t start = xTaskGetTickCount();
    while (xTaskGetTickCount() - start < pdMS_TO_TICKS(5100) && count < capacity) {
        Light result;
        if (xQueueReceive(scanning, &result, pdMS_TO_TICKS(60)) != pdTRUE) {
            continue;
        }
        size_t i = 0;
        while (i < count && (results[i].address_type != result.address_type ||
                            memcmp(results[i].address, result.address, sizeof(result.address)))) {
            i++;
        }
        if (i == count) {
            results[count++] = result;
        }
    }
    if (ble_gap_disc_active()) {
        ble_gap_disc_cancel();
    }
    return (int)count;
}

static int service_cb(uint16_t conn, const struct ble_gatt_error *error,
                      const struct ble_gatt_svc *service, void *arg)
{
    (void)conn;
    (void)arg;
    if (!error->status) {
        report(0, service->start_handle, service->end_handle);
        return BLE_HS_EDONE;
    }
    report(error->status, 0, 0);
    return 0;
}

static int char_cb(uint16_t conn, const struct ble_gatt_error *error,
                   const struct ble_gatt_chr *characteristic, void *arg)
{
    (void)conn;
    (void)arg;
    if (!error->status) {
        report(0, characteristic->val_handle, characteristic->properties);
        return BLE_HS_EDONE;
    }
    report(error->status, 0, 0);
    return 0;
}

static bool wait_for_result(Result *result, uint32_t timeout_ms)
{
    return xQueueReceive(completed, result, pdMS_TO_TICKS(timeout_ms)) == pdTRUE &&
           result->status == 0;
}

static Session *session_for(const Light *light)
{
    Session *slot = NULL;
    struct ble_gap_conn_desc descriptor;
    for (size_t i = 0; i < MAX_SESSIONS; i++) {
        Session *session = &sessions[i];
        if (!session->write || ble_gap_conn_find(session->conn, &descriptor) ||
            ble_addr_cmp(&session->peer, &descriptor.peer_ota_addr)) {
            session->write = 0;
            slot = session;
            continue;
        }
        if (session->peer.type == light->address_type &&
            memcmp(session->peer.val, light->address, sizeof(light->address)) == 0) {
            return session;
        }
    }
    return slot;
}

bool radio_connect(const Light *light)
{
    if (!ready || !light_valid(light) || light->link != LTF) {
        return false;
    }
    Session *session = session_for(light);
    if (!session || session->write) {
        return session != NULL;
    }
    ble_addr_t peer = {.type = light->address_type};
    memcpy(peer.val, light->address, sizeof(peer.val));
    Result connected, service, chr;
    xQueueReset(completed);
    if (ble_gap_connect(own_type, &peer, 3000, NULL, gap_event, NULL) ||
        !wait_for_result(&connected, 3400)) {
        return false;
    }

    if (ble_gattc_disc_svc_by_uuid(connected.first, BLE_UUID16_DECLARE(0xfff0), service_cb, NULL) ||
        !wait_for_result(&service, 1500) ||
        ble_gattc_disc_chrs_by_uuid(connected.first, service.first, service.last,
                                  BLE_UUID16_DECLARE(0xfff3), char_cb, NULL) ||
        !wait_for_result(&chr, 1500) || !(chr.last & BLE_GATT_CHR_PROP_WRITE_NO_RSP)) {
        ble_gap_terminate(connected.first, BLE_ERR_REM_USER_CONN_TERM);
        return false;
    }
    *session = (Session){.peer = peer, .conn = connected.first, .write = chr.first};
    return true;
}

void radio_release_lights(void)
{
    struct ble_gap_conn_desc desc;
    for (size_t i = 0; i < MAX_SESSIONS; i++) {
        Session *session = &sessions[i];
        if (session->write && ble_gap_conn_find(session->conn, &desc) == 0 &&
            ble_addr_cmp(&session->peer, &desc.peer_ota_addr) == 0) {
            ble_gap_terminate(session->conn, BLE_ERR_REM_USER_CONN_TERM);
        }
        session->write = 0;
    }
}

static int descriptor_cb(uint16_t conn, const struct ble_gatt_error *error, uint16_t characteristic,
                         const struct ble_gatt_dsc *descriptor, void *arg)
{
    (void)conn;
    (void)characteristic;
    (void)arg;
    if (error->status) {
        report(error->status, 0, 0);
    } else if (!ble_uuid_cmp(&descriptor->uuid.u, BLE_UUID16_DECLARE(0x2902))) {
        report(0, descriptor->handle, 0);
        return BLE_HS_EDONE;
    }
    return 0;
}

static int wrote_cb(uint16_t conn, const struct ble_gatt_error *error,
                    struct ble_gatt_attr *attribute, void *arg)
{
    (void)conn;
    (void)attribute;
    (void)arg;
    report(error->status, 0, 0);
    return 0;
}

static bool write_confirmed(uint16_t handle, const uint8_t *bytes, size_t size)
{
    Result result;
    xQueueReset(completed);
    return ble_gattc_write_flat(camera_conn, handle, bytes, size, wrote_cb, NULL) == 0 &&
           wait_for_result(&result, 1500);
}

static bool find_nikon_char(Result service, const ble_uuid_t *uuid, Result *characteristic)
{
    xQueueReset(completed);
    return ble_gattc_disc_chrs_by_uuid(camera_conn, service.first, service.last, uuid, char_cb, NULL) == 0 &&
           wait_for_result(characteristic, 1500);
}

static bool enable_indications(Result service, Result characteristic)
{
    Result cccd;
    const uint8_t enable[] = {2, 0};
    xQueueReset(completed);
    return (characteristic.last & BLE_GATT_CHR_PROP_INDICATE) &&
           ble_gattc_disc_all_dscs(camera_conn, characteristic.first, service.last, descriptor_cb, NULL) == 0 &&
           wait_for_result(&cccd, 1500) &&
           write_confirmed(cccd.first, enable, sizeof(enable));
}

static bool nikon_handshake(uint32_t id)
{
    Result service, pair, status, control;
    xQueueReset(completed);
    if (ble_gattc_disc_svc_by_uuid(camera_conn, &nikon_service.u, service_cb, NULL) ||
        !wait_for_result(&service, 1500) ||
        !find_nikon_char(service, &nikon_status.u, &status) ||
        !find_nikon_char(service, &nikon_pair.u, &pair) ||
        !find_nikon_char(service, &nikon_control.u, &control) ||
        !enable_indications(service, status) || !enable_indications(service, pair)) {
        return false;
    }
    camera_indication_conn = camera_conn;
    camera_pair_handle = pair.first;
    xQueueReset(camera_stages);
    uint8_t hello[17] = {1};
    uint32_t nonce = esp_random();
    hello[8] = 1;
    memcpy(hello + 9, &id, sizeof(id));
    memcpy(hello + 13, &nonce, sizeof(nonce));
    uint8_t request[17] = {3}, reply[17];
    const uint8_t expected[17] = {2};
    if (!write_confirmed(pair.first, hello, sizeof(hello)) ||
        xQueueReceive(camera_stages, reply, pdMS_TO_TICKS(4000)) != pdTRUE ||
        memcmp(reply, expected, sizeof(expected)) != 0 ||
        !write_confirmed(pair.first, request, sizeof(request)) ||
        xQueueReceive(camera_stages, reply, pdMS_TO_TICKS(4000)) != pdTRUE ||
        reply[0] != 4 || memcmp(reply + 1, request + 1, 8) != 0) {
        return false;
    }
    camera_control = control.first;
    return true;
}

bool radio_camera_connect(bool pair)
{
    if (!ready) {
        return false;
    }
    struct ble_gap_conn_desc desc;
    if (camera_control && ble_gap_conn_find(camera_conn, &desc) == 0) {
        return !pair;
    }
    camera_control = 0;
    nvs_handle_t handle;
    if (nvs_open("console", NVS_READWRITE, &handle) != ESP_OK) {
        return false;
    }
    uint32_t id = 0;
    if (!pair && nvs_get_u32(handle, "nikon_id", &id) != ESP_OK) {
        nvs_close(handle);
        return false;
    }

    camera_search_id = pair ? 0 : id;
    struct ble_gap_disc_params params = {.filter_duplicates = 1};
    ble_addr_t peer;
    xQueueReset(camera_peers);
    if (ble_gap_disc(own_type, 5000, &params, gap_event, (void *)1)) {
        nvs_close(handle);
        return false;
    }
    bool found = xQueueReceive(camera_peers, &peer, pdMS_TO_TICKS(5150)) == pdTRUE;
    if (ble_gap_disc_active()) {
        ble_gap_disc_cancel();
    }
    Result connected;
    xQueueReset(completed);
    if (!found || ble_gap_connect(own_type, &peer, 3000, NULL, gap_event, NULL) ||
        !wait_for_result(&connected, 3400)) {
        nvs_close(handle);
        return false;
    }
    camera_conn = connected.first;
    if (pair) {
        id = esp_random() | 1u;
    }
    bool ok = nikon_handshake(id);
    if (pair && ok) {
        ok = nvs_set_u32(handle, "nikon_id", id) == ESP_OK && nvs_commit(handle) == ESP_OK;
    }
    nvs_close(handle);
    if (!ok) {
        camera_control = 0;
        ble_gap_terminate(camera_conn, BLE_ERR_REM_USER_CONN_TERM);
    }
    return ok;
}

bool radio_camera_trigger(bool video)
{
    struct ble_gap_conn_desc desc;
    if (!camera_control || ble_gap_conn_find(camera_conn, &desc) != 0) {
        return false;
    }
    uint8_t command[] = {video ? 3 : 2, 2};
    bool pressed = write_confirmed(camera_control, command, sizeof(command));
    vTaskDelay(pdMS_TO_TICKS(80));
    command[1] = 0;
    bool released = write_confirmed(camera_control, command, sizeof(command));
    return pressed && released;
}

bool radio_send(const Lamp *lamp, Change change)
{
    if (!ready || !light_valid(&lamp->light)) {
        return false;
    }
    Frame frame = light_frame(lamp, change, ++sequence);
    if (lamp->light.link == LTF) {
        if (!radio_connect(&lamp->light)) {
            return false;
        }
        Session *session = session_for(&lamp->light);
        return session && session->write &&
               ble_gattc_write_no_rsp_flat(session->conn, session->write, frame.bytes, frame.size) == 0;
    }
    struct ble_gap_adv_params params = {.conn_mode = BLE_GAP_CONN_MODE_NON,
                                         .disc_mode = BLE_GAP_DISC_MODE_GEN,
                                         .itvl_min = 160, .itvl_max = 160};
    if (ble_gap_adv_set_data(frame.bytes, frame.size) ||
        ble_gap_adv_start(own_type, NULL, BLE_HS_FOREVER, &params, gap_event, NULL)) {
        return false;
    }
    unsigned duration = change == BIND ? 1800 : lamp->light.link == LYD ? 1600 : 240;
    vTaskDelay(pdMS_TO_TICKS(duration));
    return ble_gap_adv_stop() == 0;
}
