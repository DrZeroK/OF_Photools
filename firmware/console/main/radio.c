#include "radio.h"
#include "esp_timer.h"
#include "relay.h"
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "host/ble_gap.h"
#include "host/ble_gatt.h"
#include "host/ble_hs.h"
#include "host/ble_store.h"
#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "esp_log.h"
#include "esp_random.h"
#include "mbedtls/aes.h"
#include "nvs.h"
#include "os/os_mbuf.h"
#include <stdatomic.h>

void ble_store_config_init(void);

enum { MAX_SESSIONS = 4 };
enum { SCAN_CAMERA = 1, SCAN_ADDRESS, SCAN_PROXY, PROXY_SCAN_MS = 1300, PROXY_RETRY_MS = 5000 };

typedef struct {
    ble_addr_t peer;
    uint16_t conn;
    uint16_t write;
    uint16_t notify;
    bool no_response;
    bool proxy;
    TickType_t used;
    int64_t next_write_us;
    LinkState state;
} Session;

typedef struct {
    int status;
    uint16_t first;
    uint16_t last;
} Result;

typedef struct {
    uint16_t conn;
    uint8_t size;
    uint8_t data[64];
} Notice;

typedef struct {
    ble_uuid_any_t service, write, notify;
    bool has_notify;
    unsigned gap_ms;
} Profile;

static QueueHandle_t scanning, completed, notices;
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

typedef struct {
    MeshNetwork network;
    MeshNode nodes[LIGHT_LIMIT];
} MeshStore;

static MeshStore mesh;
static bool mesh_known;
static MeshProxyIdentity proxy_identity;
static uint16_t proxy_elements[LIGHT_LIMIT];
static int64_t proxy_retry_us;
// Sequence numbers are reserved in NVS in blocks so a reboot never reuses one (replay protection).
static uint32_t mesh_seq, mesh_seq_reserved;
enum { MESH_SEQ_BLOCK = 256 };

void mesh_aes(const uint8_t key[16], const uint8_t in[16], uint8_t out[16])
{
    mbedtls_aes_context aes;
    mbedtls_aes_init(&aes);
    mbedtls_aes_setkey_enc(&aes, key, 128);
    mbedtls_aes_crypt_ecb(&aes, MBEDTLS_AES_ENCRYPT, in, out);
    mbedtls_aes_free(&aes);
}

static void mesh_load(void)
{
    nvs_handle_t handle;
    size_t size = sizeof(mesh);
    if (nvs_open("console", NVS_READONLY, &handle) != ESP_OK) {
        return;
    }
    mesh_known = nvs_get_blob(handle, "mesh", &mesh, &size) == ESP_OK && size == sizeof(mesh);
    if (nvs_get_u32(handle, "mesh_seq", &mesh_seq_reserved) == ESP_OK) {
        mesh_seq = mesh_seq_reserved;
    }
    nvs_close(handle);
}

static void prepare_proxy_search(void)
{
    proxy_identity = mesh_proxy_identity(mesh.network.net_key);
    for (size_t i = 0; i < LIGHT_LIMIT; ++i) {
        proxy_elements[i] = mesh.nodes[i].element;
    }
    radio_retry_mesh();
}

bool radio_mesh_set(const MeshNetwork *network, const MeshNode nodes[LIGHT_LIMIT])
{
    nvs_handle_t handle;
    MeshStore next = {.network = *network};
    memcpy(next.nodes, nodes, sizeof(next.nodes));
    if (nvs_open("console", NVS_READWRITE, &handle) != ESP_OK) {
        return false;
    }
    bool ok = nvs_set_blob(handle, "mesh", &next, sizeof(next)) == ESP_OK && nvs_commit(handle) == ESP_OK;
    nvs_close(handle);
    if (ok) {
        if (mesh_known && memcmp(mesh.network.net_key, next.network.net_key, sizeof(mesh.network.net_key))) {
            radio_release_lights();
        }
        mesh = next;
        mesh_known = true;
        prepare_proxy_search();
    }
    return ok;
}

static bool mesh_reserve(void)
{
    if (mesh_seq + MESH_SEGMENTS <= mesh_seq_reserved) {
        return true;
    }
    nvs_handle_t handle;
    const uint32_t reserved = mesh_seq + MESH_SEQ_BLOCK;
    if (reserved > 0xffffff || nvs_open("console", NVS_READWRITE, &handle) != ESP_OK) {
        return false;
    }
    bool ok = nvs_set_u32(handle, "mesh_seq", reserved) == ESP_OK && nvs_commit(handle) == ESP_OK;
    nvs_close(handle);
    if (ok) {
        mesh_seq_reserved = reserved;
    }
    return ok;
}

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
    notices = xQueueCreate(8, sizeof(Notice));
    if (!scanning || !completed || !camera_peers || !camera_stages || !notices ||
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
    mesh_load();
    if (mesh_known) {
        prepare_proxy_search();
    }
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

void radio_retry_mesh(void)
{
    proxy_retry_us = 0;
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
    if (event->type == BLE_GAP_EVENT_REPEAT_PAIRING) {
        // The camera forgot an earlier attempt's bond; drop ours so it can pair afresh.
        struct ble_gap_conn_desc desc;
        if (ble_gap_conn_find(event->repeat_pairing.conn_handle, &desc) == 0) {
            ble_store_util_delete_peer(&desc.peer_id_addr);
        }
        ESP_LOGI("nikon", "repeat pairing, old bond deleted");
        return BLE_GAP_REPEAT_PAIRING_RETRY;
    }
    if (event->type == BLE_GAP_EVENT_DISCONNECT && event->disconnect.conn.conn_handle == camera_conn) {
        ESP_LOGI("nikon", "camera disconnected, reason 0x%x", event->disconnect.reason);
        // The handle may be reused by a lamp; never treat it as the camera again.
        camera_control = 0;
        camera_conn = BLE_HS_CONN_HANDLE_NONE;
        camera_indication_conn = BLE_HS_CONN_HANDLE_NONE;
    }
    if (event->type == BLE_GAP_EVENT_ENC_CHANGE) {
        ESP_LOGI("nikon", "encryption status %d", event->enc_change.status);
        if (event->enc_change.conn_handle == camera_conn) {
            report(event->enc_change.status, event->enc_change.conn_handle, 0);
        }
    }
    if (event->type == BLE_GAP_EVENT_PASSKEY_ACTION) {
        ESP_LOGI("nikon", "passkey action %d", event->passkey.params.action);
        if (event->passkey.params.action == BLE_SM_IOACT_NUMCMP) {
            struct ble_sm_io entry = {.action = BLE_SM_IOACT_NUMCMP, .numcmp_accept = 1};
            ble_sm_inject_io(event->passkey.conn_handle, &entry);
        }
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
    if (event->type == BLE_GAP_EVENT_NOTIFY_RX) {
        for (size_t i = 0; i < MAX_SESSIONS; i++) {
            if (sessions[i].notify && sessions[i].conn == event->notify_rx.conn_handle &&
                sessions[i].notify == event->notify_rx.attr_handle) {
                Notice notice = {.conn = sessions[i].conn};
                uint16_t size = OS_MBUF_PKTLEN(event->notify_rx.om);
                notice.size = size > sizeof(notice.data) ? sizeof(notice.data) : size;
                if (os_mbuf_copydata(event->notify_rx.om, 0, notice.size, notice.data) == 0) {
                    xQueueSend(notices, &notice, 0);
                }
                break;
            }
        }
    }
    if (event->type != BLE_GAP_EVENT_DISC) {
        return 0;
    }
    if (arg == (void *)SCAN_ADDRESS) {
        // Address-type lookup: every advertiser is a candidate, the caller matches the address.
        Light seen = {.address_type = event->disc.addr.type};
        memcpy(seen.address, event->disc.addr.val, sizeof(seen.address));
        xQueueSend(scanning, &seen, 0);
        return 0;
    }
    struct ble_hs_adv_fields fields;
    if (ble_hs_adv_parse_fields(&fields, event->disc.data, event->disc.length_data)) {
        return 0;
    }
    if (arg == (void *)SCAN_PROXY) {
        if (event->disc.event_type == BLE_HCI_ADV_RPT_EVTYPE_ADV_IND &&
            mesh_proxy_matches(&proxy_identity, fields.svc_data_uuid16, fields.svc_data_uuid16_len,
                               proxy_elements, LIGHT_LIMIT)) {
            Light seen = {.address_type = event->disc.addr.type};
            memcpy(seen.address, event->disc.addr.val, sizeof(seen.address));
            xQueueSend(scanning, &seen, 0);
        }
        return 0;
    }
    if (arg) {
        const uint32_t wanted = camera_search_id;
        bool service = false;
        for (size_t i = 0; i < fields.num_uuids128; i++) {
            service |= ble_uuid_cmp(&fields.uuids128[i].u, &nikon_service.u) == 0;
        }
        uint32_t advertised_id = 0;
        const bool nikon = fields.mfg_data_len >= 6 && fields.mfg_data[0] == 0x99 && fields.mfg_data[1] == 0x03;
        if (nikon) {
            memcpy(&advertised_id, fields.mfg_data + 2, sizeof(advertised_id));
        }
        if (service || nikon) {
            ESP_LOGI("nikon", "advert service=%d mfg_len=%u id=%08lx wanted=%08lx", service,
                     fields.mfg_data_len, (unsigned long)advertised_id, (unsigned long)wanted);
        }
        // NimBLE reports the advert and the scan response separately, and a paired Zf may carry
        // its Nikon manufacturer data in a packet without the service UUID, so reconnect matches
        // on the remote id alone.
        if ((!wanted && service && !fields.mfg_data_len) || (wanted && nikon && wanted == advertised_id)) {
            xQueueSend(camera_peers, &event->disc.addr, 0);
        }
        return 0;
    }
    Light result;
    if (!fields.name || event->disc.event_type == BLE_HCI_ADV_RPT_EVTYPE_NONCONN_IND ||
        !light_from_name(&result, (const char *)fields.name, fields.name_len)) {
        return 0;
    }
    result.address_type = event->disc.addr.type;
    memcpy(result.address, event->disc.addr.val, sizeof(result.address));
    xQueueSend(scanning, &result, 0);
    return 0;
}

int radio_scan(Link link, Light results[], size_t capacity)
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
        if (xQueueReceive(scanning, &result, pdMS_TO_TICKS(60)) != pdTRUE || result.link != link) {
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

static bool same_lamp(const Session *session, const Light *light)
{
    return (light->address_type == ADDRESS_UNKNOWN || session->peer.type == light->address_type) &&
           memcmp(session->peer.val, light->address, sizeof(light->address)) == 0;
}

// Returns the lamp's live session, else a free slot; when all are busy the least recently used
// lamp is disconnected so any number of GATT lamps can share the controller's connections.
static bool camera_live(void)
{
    struct ble_gap_conn_desc descriptor;
    return camera_conn != BLE_HS_CONN_HANDLE_NONE && ble_gap_conn_find(camera_conn, &descriptor) == 0;
}

// Lamps and the camera share CONFIG_BT_NIMBLE_MAX_CONNECTIONS (= MAX_SESSIONS) links.
static Session *session_for(const Light *light)
{
    Session *slot = NULL, *oldest = NULL;
    struct ble_gap_conn_desc descriptor;
    size_t live = camera_live();
    for (size_t i = 0; i < MAX_SESSIONS; i++) {
        Session *session = &sessions[i];
        if (!session->write || ble_gap_conn_find(session->conn, &descriptor) ||
            ble_addr_cmp(&session->peer, &descriptor.peer_ota_addr)) {
            session->write = session->notify = 0;
            slot = session;
            continue;
        }
        // Any proxy of the network relays to every mesh lamp, as in the app.
        if (same_lamp(session, light) || (session->proxy && link_uses_mesh(light->link))) {
            return session;
        }
        live++;
        if (!oldest || (int32_t)(session->used - oldest->used) < 0) {
            oldest = session;
        }
    }
    if ((!slot || live >= MAX_SESSIONS) && oldest) {
        ble_gap_terminate(oldest->conn, BLE_ERR_REM_USER_CONN_TERM);
        oldest->write = oldest->notify = 0;
        vTaskDelay(pdMS_TO_TICKS(150));
        slot = oldest;
    }
    return slot;
}

static Profile profile_for(Link link)
{
    // 128-bit UUIDs are little-endian: f000aa6x-0451-4000-b000-000000000000 and d44bc439-…-92541612960x.
    static const ble_uuid128_t yongnuo = BLE_UUID128_INIT(0, 0, 0, 0, 0, 0, 0, 0xb0, 0, 0x40, 0x51, 0x04,
                                                          0x60, 0xaa, 0, 0xf0);
    static const ble_uuid128_t zhiyun = BLE_UUID128_INIT(0x00, 0x96, 0x12, 0x16, 0x54, 0x92, 0x75, 0xb5,
                                                         0xa2, 0x45, 0xfd, 0xab, 0x39, 0xc4, 0x4b, 0xd4);
    Profile profile = {.gap_ms = 60};
    profile.service.u16 = *(ble_uuid16_t *)BLE_UUID16_DECLARE(0xfff0);
    profile.write.u16 = *(ble_uuid16_t *)BLE_UUID16_DECLARE(0xfff2);
    profile.notify.u16 = *(ble_uuid16_t *)BLE_UUID16_DECLARE(0xfff1);
    profile.has_notify = true;
    switch (link) {
    case LTF:
        profile.write.u16.value = 0xfff3;
        profile.has_notify = false;
        break;
    case SJTY:
        profile.gap_ms = 100;
        break;
    case YONGNUO:
        profile.gap_ms = 80;
        profile.service.u128 = yongnuo;
        profile.write.u128 = yongnuo;
        profile.write.u128.value[12] = 0x63;
        profile.notify.u128 = yongnuo;
        profile.notify.u128.value[12] = 0x61;
        break;
    case ZHIYUN:
        profile.service.u16.value = 0xfee9;
        profile.write.u128 = zhiyun;
        profile.notify.u128 = zhiyun;
        profile.notify.u128.value[0] = 0x01;
        break;
    default:
        if (link_uses_mesh(link)) {
            // Mesh Proxy service: Data In / Data Out. 120 ms between messages as the app's drivers wait.
            profile.gap_ms = 120;
            profile.service.u16.value = 0x1828;
            profile.write.u16.value = 0x2add;
            profile.notify.u16.value = 0x2ade;
        }
        break;
    }
    return profile;
}

static bool resolve_type(ble_addr_t *peer)
{
    struct ble_gap_disc_params params = {.filter_duplicates = 1};
    xQueueReset(scanning);
    if (ble_gap_disc(own_type, 4000, &params, gap_event, (void *)SCAN_ADDRESS)) {
        return false;
    }
    bool found = false;
    TickType_t start = xTaskGetTickCount();
    while (!found && xTaskGetTickCount() - start < pdMS_TO_TICKS(4100)) {
        Light seen;
        if (xQueueReceive(scanning, &seen, pdMS_TO_TICKS(60)) == pdTRUE &&
            !memcmp(seen.address, peer->val, sizeof(peer->val))) {
            peer->type = seen.address_type;
            found = true;
        }
    }
    if (ble_gap_disc_active()) {
        ble_gap_disc_cancel();
    }
    return found;
}

static bool find_proxy(ble_addr_t *peer)
{
    const struct ble_gap_disc_params params = {.itvl = 48, .window = 48, .filter_duplicates = 1, .passive = 1};
    xQueueReset(scanning);
    if (ble_gap_disc(own_type, PROXY_SCAN_MS, &params, gap_event, (void *)SCAN_PROXY)) {
        return false;
    }
    Light seen;
    const bool found = xQueueReceive(scanning, &seen, pdMS_TO_TICKS(PROXY_SCAN_MS + 50)) == pdTRUE;
    if (ble_gap_disc_active()) {
        ble_gap_disc_cancel();
    }
    if (found) {
        peer->type = seen.address_type;
        memcpy(peer->val, seen.address, sizeof(peer->val));
    }
    ESP_LOGI("radio", "mesh proxy scan: %s", found ? "found" : "none");
    return found;
}

static int wrote_cb(uint16_t conn, const struct ble_gatt_error *error,
                    struct ble_gatt_attr *attribute, void *arg);
static int descriptor_cb(uint16_t conn, const struct ble_gatt_error *error, uint16_t characteristic,
                         const struct ble_gatt_dsc *descriptor, void *arg);

static bool write_confirmed_on(uint16_t conn, uint16_t handle, const uint8_t *bytes, size_t size)
{
    Result result;
    xQueueReset(completed);
    return ble_gattc_write_flat(conn, handle, bytes, size, wrote_cb, NULL) == 0 &&
           wait_for_result(&result, 1500);
}

static bool session_write(Session *session, const uint8_t *bytes, size_t size)
{
    session->used = xTaskGetTickCount();
    return session->no_response ? ble_gattc_write_no_rsp_flat(session->conn, session->write, bytes, size) == 0
                                : write_confirmed_on(session->conn, session->write, bytes, size);
}

// Collects notifications from one connection until `done` accepts the buffer or time runs out.
static bool await_reply(const Session *session, uint8_t *buffer, size_t capacity, unsigned timeout_ms,
                        bool (*done)(const uint8_t *, size_t, LinkState *), LinkState *state)
{
    size_t size = 0;
    TickType_t start = xTaskGetTickCount();
    while (xTaskGetTickCount() - start < pdMS_TO_TICKS(timeout_ms)) {
        Notice notice;
        if (xQueueReceive(notices, &notice, pdMS_TO_TICKS(40)) != pdTRUE || notice.conn != session->conn) {
            continue;
        }
        size_t part = notice.size > capacity - size ? capacity - size : notice.size;
        memcpy(buffer + size, notice.data, part);
        size += part;
        if (done(buffer, size, state)) {
            return true;
        }
        if (size == capacity) {
            size = 0;
        }
    }
    return false;
}

static bool yongnuo_status(const uint8_t *data, size_t size, LinkState *state)
{
    static const uint16_t decimal[] = {287, 1044, 1051, 1053, 1052};
    for (size_t i = 0; i + 7 <= size; i++) {
        if (data[i] == 0xae && data[i + 1] == 0x23 && data[i + 6]) {
            uint16_t product = data[i + 3] << 8 | data[i + 4];
            state->channel = data[i + 6];
            state->decimal = false;
            for (size_t j = 0; j < sizeof(decimal) / sizeof(decimal[0]); j++) {
                state->decimal |= product == decimal[j];
            }
            return true;
        }
    }
    return false;
}

static bool zhiyun_id(const uint8_t *data, size_t size, LinkState *state)
{
    for (size_t i = 0; i + 14 <= size; i++) {
        uint16_t body = data[i + 2] | data[i + 3] << 8;
        if (data[i] != 0x24 || data[i + 1] != 0x3c || body != 8 || i + 12 + 2 > size) {
            continue;
        }
        const uint8_t *frame = data + i;
        uint16_t crc = frame[12] | frame[13] << 8;
        if (crc == crc16_xmodem(frame + 4, 8) && frame[4] == 0x01 && frame[5] == 0 &&
            frame[8] == 0x05 && frame[9] == 0x20) {
            state->target = frame[10] | frame[11] << 8;
            return true;
        }
    }
    return false;
}

static bool handshake(Session *session, const Light *light)
{
    uint8_t buffer[64];
    if (light->link == YONGNUO) {
        const uint8_t query[] = {0xae, 0x22, 0x04, 0x56};
        session->state.channel = 1;
        // Without a reply the app also keeps channel 1.
        return session_write(session, query, sizeof(query)) &&
               (await_reply(session, buffer, sizeof(buffer), 800, yongnuo_status, &session->state), true);
    }
    if (light->link == ZHIYUN) {
        Frame query = zhiyun_frame(++session->state.sequence, 0x2005, NULL, 0);
        if (session_write(session, query.bytes, query.size) &&
            await_reply(session, buffer, sizeof(buffer), 1250, zhiyun_id, &session->state)) {
            return true;
        }
        // shortcut: the app also verifies the target by reading brightness; X100 falls back to 0x8003.
        session->state.target = 0x8003;
        return light->group == 1;
    }
    return true;
}

bool radio_connect(const Light *light)
{
    const bool proxy = link_uses_mesh(light->link);
    if (!ready || !light_valid(light) || !(link_uses_gatt(light->link) || (proxy && mesh_known))) {
        return false;
    }
    if (proxy && esp_timer_get_time() < proxy_retry_us) {
        return false;
    }
    Session *session = session_for(light);
    if (!session || session->write) {
        return session != NULL;
    }
    ble_addr_t peer = {.type = light->address_type};
    memcpy(peer.val, light->address, sizeof(peer.val));
    if (proxy ? !find_proxy(&peer) : light->address_type == ADDRESS_UNKNOWN && !resolve_type(&peer)) {
        if (proxy) {
            proxy_retry_us = esp_timer_get_time() + PROXY_RETRY_MS * 1000;
        }
        return false;
    }
    const Profile profile = profile_for(light->link);
    Result connected, service, write = {0}, notify, cccd;
    xQueueReset(completed);
    if (ble_gap_connect(own_type, &peer, 3000, NULL, gap_event, NULL) ||
        !wait_for_result(&connected, 3400)) {
        if (proxy) {
            proxy_retry_us = esp_timer_get_time() + PROXY_RETRY_MS * 1000;
        }
        return false;
    }
    const uint16_t conn = connected.first;
    bool ok = ble_gattc_disc_svc_by_uuid(conn, &profile.service.u, service_cb, NULL) == 0 &&
              wait_for_result(&service, 1500) &&
              ble_gattc_disc_chrs_by_uuid(conn, service.first, service.last, &profile.write.u, char_cb, NULL) == 0 &&
              wait_for_result(&write, 1500) &&
              (write.last & (BLE_GATT_CHR_PROP_WRITE_NO_RSP | BLE_GATT_CHR_PROP_WRITE)) &&
              (light->link != LTF || (write.last & BLE_GATT_CHR_PROP_WRITE_NO_RSP));
    *session = (Session){.peer = peer, .conn = conn, .write = write.first, .used = xTaskGetTickCount(),
                         .no_response = (write.last & BLE_GATT_CHR_PROP_WRITE_NO_RSP) != 0, .proxy = proxy};
    if (ok && profile.has_notify) {
        const uint8_t enable[] = {1, 0};
        xQueueReset(completed);
        ok = ble_gattc_disc_chrs_by_uuid(conn, service.first, service.last, &profile.notify.u, char_cb, NULL) == 0 &&
             wait_for_result(&notify, 1500) &&
             ble_gattc_disc_all_dscs(conn, notify.first, service.last, descriptor_cb, NULL) == 0 &&
             wait_for_result(&cccd, 1500) && write_confirmed_on(conn, cccd.first, enable, sizeof(enable));
        session->notify = ok ? notify.first : 0;
    }
    xQueueReset(notices);
    if (!ok || !handshake(session, light)) {
        session->write = session->notify = 0;
        ble_gap_terminate(conn, BLE_ERR_REM_USER_CONN_TERM);
        if (proxy) {
            proxy_retry_us = esp_timer_get_time() + PROXY_RETRY_MS * 1000;
        }
        return false;
    }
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
        session->write = session->notify = 0;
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

// A Zf that has saved the remote refuses writes until the link is encrypted. Like NimBLE-Arduino
// (used by furble), answer that refusal by securing the link and writing once more.
static bool write_confirmed(uint16_t handle, const uint8_t *bytes, size_t size)
{
    Result result = {0};
    xQueueReset(completed);
    if (ble_gattc_write_flat(camera_conn, handle, bytes, size, wrote_cb, NULL) == 0 &&
        wait_for_result(&result, 1500)) {
        return true;
    }
    ESP_LOGI("nikon", "write 0x%04x status 0x%x", handle, result.status);
    if (result.status != BLE_HS_ATT_ERR(BLE_ATT_ERR_INSUFFICIENT_AUTHEN) &&
        result.status != BLE_HS_ATT_ERR(BLE_ATT_ERR_INSUFFICIENT_ENC)) {
        return false;
    }
    xQueueReset(completed);
    bool secured = ble_gap_security_initiate(camera_conn) == 0 && wait_for_result(&result, 8000);
    ESP_LOGI("nikon", "security %s, status 0x%x", secured ? "ok" : "failed", result.status);
    return secured && write_confirmed_on(camera_conn, handle, bytes, size);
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

static bool nikon_handshake(uint32_t id, uint32_t nonce)
{
    Result service, pair, status, control;
    xQueueReset(completed);
    if (ble_gattc_disc_svc_by_uuid(camera_conn, &nikon_service.u, service_cb, NULL) ||
        !wait_for_result(&service, 1500) ||
        !find_nikon_char(service, &nikon_status.u, &status) ||
        !find_nikon_char(service, &nikon_pair.u, &pair) ||
        !find_nikon_char(service, &nikon_control.u, &control) ||
        !enable_indications(service, status) || !enable_indications(service, pair)) {
        ESP_LOGI("nikon", "service discovery or indications failed");
        return false;
    }
    camera_indication_conn = camera_conn;
    camera_pair_handle = pair.first;
    xQueueReset(camera_stages);
    uint8_t hello[17] = {1};
    hello[8] = 1;
    memcpy(hello + 9, &id, sizeof(id));
    memcpy(hello + 13, &nonce, sizeof(nonce));
    uint8_t request[17] = {3}, reply[17];
    const uint8_t expected[17] = {2};
    // furble waits up to 10 s per stage; the camera may be slow to store the remote.
    bool first = write_confirmed(pair.first, hello, sizeof(hello)) &&
                 xQueueReceive(camera_stages, reply, pdMS_TO_TICKS(10000)) == pdTRUE;
    ESP_LOGI("nikon", "stage 1 %s reply %02x", first ? "got" : "no", first ? reply[0] : 0);
    if (!first || memcmp(reply, expected, sizeof(expected)) != 0) {
        return false;
    }
    bool second = write_confirmed(pair.first, request, sizeof(request)) &&
                  xQueueReceive(camera_stages, reply, pdMS_TO_TICKS(10000)) == pdTRUE;
    ESP_LOGI("nikon", "stage 2 %s reply %02x", second ? "got" : "no", second ? reply[0] : 0);
    if (!second || reply[0] != 4 || memcmp(reply + 1, request + 1, 8) != 0) {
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
    // The camera saves the remote as id plus nonce and drops a reconnect whose nonce differs,
    // so both are kept; pairings made before the nonce was stored must be paired again.
    uint32_t id = 0, nonce = 0;
    if (!pair && (nvs_get_u32(handle, "nikon_id", &id) != ESP_OK ||
                  nvs_get_u32(handle, "nikon_nonce", &nonce) != ESP_OK)) {
        ESP_LOGI("nikon", "no saved remote, pair first");
        nvs_close(handle);
        return false;
    }

    camera_search_id = pair ? 0 : id;
    struct ble_gap_disc_params params = {.filter_duplicates = 1};
    ble_addr_t peer;
    xQueueReset(camera_peers);
    const int32_t scan_ms = pair ? 15000 : 8000;
    if (ble_gap_disc(own_type, scan_ms, &params, gap_event, (void *)SCAN_CAMERA)) {
        nvs_close(handle);
        return false;
    }
    bool found = xQueueReceive(camera_peers, &peer, pdMS_TO_TICKS(scan_ms + 150)) == pdTRUE;
    ESP_LOGI("nikon", "%s camera %s", pair ? "pairing" : "reconnect", found ? "found" : "not found");
    if (ble_gap_disc_active()) {
        ble_gap_disc_cancel();
    }
    // Free the least recently used lamp link if lamps hold every connection.
    Session *oldest = NULL;
    size_t live = 0;
    struct ble_gap_conn_desc lamp;
    for (size_t i = 0; i < MAX_SESSIONS; i++) {
        if (sessions[i].write && ble_gap_conn_find(sessions[i].conn, &lamp) == 0) {
            live++;
            if (!oldest || (int32_t)(sessions[i].used - oldest->used) < 0) {
                oldest = &sessions[i];
            }
        }
    }
    if (found && live >= MAX_SESSIONS) {
        ble_gap_terminate(oldest->conn, BLE_ERR_REM_USER_CONN_TERM);
        oldest->write = oldest->notify = 0;
        vTaskDelay(pdMS_TO_TICKS(150));
    }
    Result connected;
    xQueueReset(completed);
    if (!found || ble_gap_connect(own_type, &peer, 3000, NULL, gap_event, NULL) ||
        !wait_for_result(&connected, 3400)) {
        ESP_LOGI("nikon", "connect %s", found ? "failed" : "skipped");
        nvs_close(handle);
        return false;
    }
    camera_conn = connected.first;
    ESP_LOGI("nikon", "connected, id=%08lx", (unsigned long)id);
    if (pair) {
        // ML-L7 remote ids start with byte 0x01 on the wire (furble); the id is stored little-endian.
        id = (esp_random() & 0xffffff00u) | 0x01u;
        nonce = esp_random();
    }
    bool ok = nikon_handshake(id, nonce);
    if (pair && ok) {
        ok = nvs_set_u32(handle, "nikon_id", id) == ESP_OK &&
             nvs_set_u32(handle, "nikon_nonce", nonce) == ESP_OK && nvs_commit(handle) == ESP_OK;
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

static bool broadcast(const Frame *frame, unsigned duration_ms)
{
    struct ble_gap_adv_params params = {.conn_mode = BLE_GAP_CONN_MODE_NON,
                                         .disc_mode = BLE_GAP_DISC_MODE_GEN,
                                         .itvl_min = 160, .itvl_max = 160};
    if (ble_gap_adv_set_data(frame->bytes, frame->size) ||
        ble_gap_adv_start(own_type, NULL, BLE_HS_FOREVER, &params, gap_event, NULL)) {
        return false;
    }
    vTaskDelay(pdMS_TO_TICKS(duration_ms));
    return ble_gap_adv_stop() == 0;
}

static LinkState elfin_state;

static void wait_for_write_slot(const Session *session)
{
    int64_t remaining;
    while ((remaining = session->next_write_us - esp_timer_get_time()) > 0) {
        vTaskDelay((remaining * configTICK_RATE_HZ + 999999) / 1000000);
    }
}

// Pairing listens right after the lamp is powered on; the app repeats pair + state for 30 s.
static bool elfin_pair(const Lamp *lamp)
{
    Lamp on = *lamp;
    on.on = true;
    const Change cycle[] = {BIND, POWER, BRIGHTNESS, TEMPERATURE};
    bool ok = true;
    for (int round = 0; round < 12 && ok; round++) {
        for (size_t i = 0; i < sizeof(cycle) / sizeof(cycle[0]) && ok; i++) {
            FrameList list = brand_frames(&on, cycle[i], &elfin_state, esp_random());
            ok = list.count && broadcast(&list.items[0], 200);
        }
    }
    return ok;
}

// Each access message becomes 1–4 network PDUs, each split into proxy PDUs for a 20-byte ATT payload.
static bool mesh_send(Session *session, const Lamp *lamp, Change change)
{
    const MeshNode *node = &mesh.nodes[lamp->light.group];
    FrameList list = mesh_frames(lamp, change, node, &session->state);
    const unsigned gap = profile_for(lamp->light.link).gap_ms;
    bool ok = list.count > 0;
    for (size_t i = 0; i < list.count && ok; i++) {
        wait_for_write_slot(session);
        MeshPdus pdus;
        ok = mesh_reserve() && mesh_access_pdus(&mesh.network, node->app_key, node->element, &mesh_seq,
                                                list.items[i].bytes, list.items[i].size, &pdus);
        for (size_t p = 0; ok && p < pdus.count; p++) {
            uint8_t proxy[2][MESH_PROXY], sizes[2];
            const size_t count = mesh_proxy_segments(pdus.bytes[p], pdus.size[p], proxy, sizes);
            for (size_t s = 0; ok && s < count; s++) {
                ok = session_write(session, proxy[s], sizes[s]);
            }
        }
        session->next_write_us = esp_timer_get_time() + 1000 * gap;
    }
    return ok;
}

bool radio_send(const Lamp *lamp, Change change)
{
    if (!ready || !light_valid(&lamp->light)) {
        return false;
    }
    const Link link = lamp->light.link;
    if (link == GC || link == LYD) {
        Frame frame = light_frame(lamp, change, ++sequence);
        return broadcast(&frame, change == BIND ? 1800 : link == LYD ? 1600 : 240);
    }
    if (link == ELFIN) {
        if (change == BIND) {
            return elfin_pair(lamp);
        }
        FrameList list = brand_frames(lamp, change, &elfin_state, esp_random());
        // Each WFTX frame is one command; the app holds it on air before the next one.
        return list.count && broadcast(&list.items[0], 600);
    }
    if (!radio_connect(&lamp->light)) {
        return false;
    }
    Session *session = session_for(&lamp->light);
    if (!session || !session->write) {
        return false;
    }
    if (link == LTF) {
        Frame frame = light_frame(lamp, change, ++sequence);
        return session_write(session, frame.bytes, frame.size);
    }
    if (link_uses_mesh(link)) {
        return mesh_send(session, lamp, change);
    }
    FrameList list = brand_frames(lamp, change, &session->state, 0);
    const unsigned gap = profile_for(link).gap_ms;
    bool ok = list.count > 0;
    for (size_t i = 0; i < list.count && ok; i++) {
        // The gap protects this connection. A write to another lamp can start immediately.
        wait_for_write_slot(session);
        ok = session_write(session, list.items[i].bytes, list.items[i].size);
        session->next_write_us = esp_timer_get_time() + 1000 * gap;
    }
    return ok;
}
