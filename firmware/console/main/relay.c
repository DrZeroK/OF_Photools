#include "relay.h"
#include <stdatomic.h>
#include <string.h>
#include "esp_random.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "host/ble_hs.h"
#include "host/ble_sm.h"
#include "os/os_mbuf.h"
#include "services/gap/ble_svc_gap.h"

#define CONSOLE_UUID(n) BLE_UUID128_INIT(0x37, 0x21, 0xb6, 0x17, 0x3a, 0xa2, 0x20, 0x91, \
                                             0x47, 0x4b, 0xa6, 0xa2, n, 0x42, 0x4c, 0x48)
static const ble_uuid128_t service = CONSOLE_UUID(0);
static const ble_uuid128_t input = CONSOLE_UUID(1);
static const ble_uuid128_t output = CONSOLE_UUID(2);
static QueueHandle_t incoming;
static atomic_bool enabled, subscribed;
static atomic_uint peer = BLE_HS_CONN_HANDLE_NONE;
static atomic_uint displayed_key = UINT32_MAX;
static uint16_t outgoing_handle;
static uint8_t stream[RELAY_PAYLOAD + 9];
static size_t buffered;

static uint16_t crc(const uint8_t *bytes, size_t size)
{
    uint16_t value = 0;
    while (size--) {
        value ^= (uint16_t)*bytes++ << 8;
        for (int bit = 0; bit < 8; bit++) {
            value = (value << 1) ^ ((value & 0x8000) ? 0x1021 : 0);
        }
    }
    return value;
}

// Each GATT write starts with offset LE16, allowing the next message to recover from a lost fragment.
static int access_input(uint16_t conn, uint16_t handle, struct ble_gatt_access_ctxt *context, void *arg)
{
    (void)handle;
    (void)arg;
    if (conn != peer || !enabled || context->op != BLE_GATT_ACCESS_OP_WRITE_CHR) {
        return BLE_ATT_ERR_WRITE_NOT_PERMITTED;
    }
    uint8_t header[2];
    size_t length = OS_MBUF_PKTLEN(context->om);
    if (length < 3 || os_mbuf_copydata(context->om, 0, 2, header)) {
        return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
    }
    size_t offset = header[0] | (size_t)header[1] << 8;
    if ((!offset || offset == buffered) && offset + length - 2 <= sizeof(stream) &&
        os_mbuf_copydata(context->om, 2, length - 2, stream + offset) == 0) {
        buffered = offset + length - 2;
    } else {
        return BLE_ATT_ERR_INVALID_OFFSET;
    }
    if (buffered < 7) {
        return 0;
    }
    uint16_t size = stream[5] | (uint16_t)stream[6] << 8;
    if (stream[0] != 'L' || stream[1] != 'H' || stream[2] != 1 || size > sizeof(stream) - 9) {
        return BLE_ATT_ERR_VALUE_NOT_ALLOWED;
    }
    if (buffered < size + 9u) {
        return 0;
    }
    uint16_t expected = stream[7 + size] | (uint16_t)stream[8 + size] << 8;
    if (buffered != size + 9u || expected != crc(stream + 2, size + 5u)) {
        return BLE_ATT_ERR_VALUE_NOT_ALLOWED;
    }
    RelayMessage message = {.type = stream[3], .seq = stream[4], .size = size};
    memcpy(message.data, stream + 7, size);
    buffered = 0;
    return xQueueSend(incoming, &message, 0) == pdTRUE ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
}

static const struct ble_gatt_svc_def services[] = {
    {
        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        .uuid = &service.u,
        .characteristics = (const struct ble_gatt_chr_def[]) {
            {.uuid = &input.u, .access_cb = access_input, .flags = BLE_GATT_CHR_F_WRITE_AUTHEN |
                   BLE_GATT_CHR_F_WRITE | BLE_GATT_CHR_F_WRITE_NO_RSP},
            {.uuid = &output.u, .access_cb = access_input, .flags = BLE_GATT_CHR_F_NOTIFY,
                   .val_handle = &outgoing_handle},
            {0},
        },
    },
    {0},
};

bool relay_register(void)
{
    incoming = xQueueCreate(18, sizeof(RelayMessage));
    ble_svc_gap_init();
    ble_svc_gap_device_name_set("LightHub Console");
    return incoming && ble_gatts_count_cfg(services) == 0 && ble_gatts_add_svcs(services) == 0;
}

static int advertising(void);

static int phone_event(struct ble_gap_event *event, void *arg)
{
    (void)arg;
    switch (event->type) {
    case BLE_GAP_EVENT_CONNECT:
        if (!event->connect.status && enabled) {
            peer = event->connect.conn_handle;
            buffered = 0;
            xQueueReset(incoming);
            ble_gap_security_initiate(peer);
        } else if (!event->connect.status) {
            ble_gap_terminate(event->connect.conn_handle, BLE_ERR_REM_USER_CONN_TERM);
        } else if (enabled) {
            advertising();
        }
        break;
    case BLE_GAP_EVENT_DISCONNECT:
        peer = BLE_HS_CONN_HANDLE_NONE;
        subscribed = false;
        displayed_key = UINT32_MAX;
        buffered = 0;
        if (enabled) {
            advertising();
        }
        break;
    case BLE_GAP_EVENT_PASSKEY_ACTION:
        if (event->passkey.conn_handle == peer && event->passkey.params.action == BLE_SM_IOACT_DISP) {
            struct ble_sm_io entry = {.action = BLE_SM_IOACT_DISP, .passkey = esp_random() % 1000000};
            displayed_key = entry.passkey;
            if (ble_sm_inject_io(peer, &entry) != 0) {
                displayed_key = UINT32_MAX;
            }
        }
        break;
    case BLE_GAP_EVENT_ENC_CHANGE:
        displayed_key = UINT32_MAX;
        if (event->enc_change.status != 0) {
            ble_gap_terminate(event->enc_change.conn_handle, BLE_ERR_REM_USER_CONN_TERM);
        }
        break;
    case BLE_GAP_EVENT_SUBSCRIBE:
        if (event->subscribe.attr_handle == outgoing_handle) {
            subscribed = event->subscribe.cur_notify;
        }
        break;
    default:
        break;
    }
    return 0;
}

static int advertising(void)
{
    struct ble_hs_adv_fields fields = {.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP,
                                       .name = (const uint8_t *)"LightHub Console",
                                       .name_len = sizeof("LightHub Console") - 1, .name_is_complete = 1};
    struct ble_gap_adv_params params = {.conn_mode = BLE_GAP_CONN_MODE_UND,
                                         .disc_mode = BLE_GAP_DISC_MODE_GEN};
    uint8_t own;
    int err = ble_hs_id_infer_auto(0, &own);
    if (err) {
        return err;
    }
    err = ble_gap_adv_set_fields(&fields);
    return err ? err : ble_gap_adv_start(own, NULL, BLE_HS_FOREVER, &params, phone_event, NULL);
}

bool relay_set_active(bool active)
{
    if (active) {
        enabled = true;
        if (advertising() != 0) {
            enabled = false;
        }
        return enabled;
    }
    enabled = false;
    subscribed = false;
    if (peer != BLE_HS_CONN_HANDLE_NONE) {
        ble_gap_terminate(peer, BLE_ERR_REM_USER_CONN_TERM);
    } else if (ble_gap_adv_active()) {
        ble_gap_adv_stop();
    }
    return true;
}

bool relay_connected(void)
{
    struct ble_gap_conn_desc desc;
    return enabled && subscribed && ble_gap_conn_find(peer, &desc) == 0 &&
           desc.sec_state.encrypted && desc.sec_state.authenticated;
}

bool relay_passkey(uint32_t *passkey)
{
    *passkey = displayed_key;
    return *passkey != UINT32_MAX;
}

bool relay_receive(RelayMessage *message, unsigned timeout_ms)
{
    return xQueueReceive(incoming, message, pdMS_TO_TICKS(timeout_ms)) == pdTRUE;
}

bool relay_send(uint8_t type, uint8_t sequence, const uint8_t *data, uint16_t size)
{
    if (!relay_connected() || size > 12) {
        return false;
    }
    uint8_t frame[21] = {'L', 'H', 1, type, sequence, size, 0};
    if (size) {
        memcpy(frame + 7, data, size);
    }
    uint16_t checksum = crc(frame + 2, size + 5);
    frame[7 + size] = checksum;
    frame[8 + size] = checksum >> 8;
    size_t length = size + 9;
    for (size_t offset = 0; offset < length; offset += 20) {
        size_t part = length - offset > 20 ? 20 : length - offset;
        struct os_mbuf *packet = ble_hs_mbuf_from_flat(frame + offset, part);
        if (!packet || ble_gatts_notify_custom(peer, outgoing_handle, packet) != 0) {
            return false;
        }
    }
    return true;
}
