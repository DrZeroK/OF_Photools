/*
 * C interface to the LightHub console protocol v1 (docs/console-protocol.md).
 * Link against liblighthub_protocol_capi.a. The console sends Hello / ListDevices / Set and
 * receives Hello / DeviceList / State / Ack from the phone app.
 */
#ifndef LIGHTHUB_CONSOLE_H
#define LIGHTHUB_CONSOLE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Largest frame: 7-byte header + 1024-byte payload + 2-byte CRC. */
#define LH_CONSOLE_MAX_FRAME 1033

/* Negative results of the encoders. */
#define LH_ERR_INVALID (-1)   /* bad argument (NULL, name over 255 bytes, unknown effect) */
#define LH_ERR_TOO_SMALL (-2) /* out buffer shorter than the frame */

/* Message types (lh_message_t.type). */
#define LH_MSG_HELLO 0x01
#define LH_MSG_LIST_DEVICES 0x02
#define LH_MSG_DEVICE_LIST 0x03
#define LH_MSG_STATE 0x04
#define LH_MSG_SET 0x05
#define LH_MSG_ACK 0x06

/* Bits of lh_set_t.mask. */
#define LH_SET_POWER (1u << 0)
#define LH_SET_BRIGHTNESS (1u << 1)
#define LH_SET_KELVIN (1u << 2)
#define LH_SET_HUE (1u << 3)
#define LH_SET_SATURATION (1u << 4)
#define LH_SET_EFFECT (1u << 5)

/* Unknown values in received state. */
#define LH_UNKNOWN_U16 0xFFFFu
#define LH_UNKNOWN_U8 0xFFu

/* A change for one light; only the fields whose mask bit is set are applied. */
typedef struct {
    uint16_t handle;
    uint8_t mask;
    uint8_t power;       /* 0 off, 1 on */
    uint16_t brightness; /* 0..1000 */
    uint16_t kelvin;
    uint16_t hue;        /* 0..359 */
    uint8_t saturation;  /* 0..100 */
    uint8_t effect;      /* 0 none, else EffectType ordinal + 1 */
} lh_set_t;

/* One light of a received device list (see lh_console_reader_device). */
typedef struct {
    uint16_t handle;
    uint8_t capabilities; /* bit0 brightness, bit1 cct, bit2 g/m, bit3 hsi, bit4 fan, bit5 effects */
    uint16_t min_kelvin;
    uint16_t max_kelvin;
    char name[256];       /* UTF-8, NUL-terminated */
} lh_device_t;

/* A received message. Fields that do not belong to `type` are zero. */
typedef struct {
    uint8_t type; /* LH_MSG_* */
    uint8_t seq;
    /* LH_MSG_HELLO */
    uint8_t role; /* 0 phone, 1 console */
    char name[256];
    /* LH_MSG_DEVICE_LIST: read the entries with lh_console_reader_device */
    uint8_t device_count;
    /* LH_MSG_STATE (unknown values are LH_UNKNOWN_*) */
    uint16_t handle;
    uint8_t connection; /* 0 disconnected, 1 connecting, 2 connected, 3 failed */
    uint8_t power;
    uint16_t brightness;
    uint16_t kelvin;
    uint16_t hue;
    uint8_t saturation;
    uint8_t mode;   /* 0 cct, 1 hsi, 2 effects */
    uint8_t effect; /* 0 none, else EffectType ordinal + 1 */
    /* LH_MSG_ACK */
    uint8_t ack_seq;
    uint8_t ack_status; /* 0 ok, 1 unknown device, 2 not connected, 3 unsupported, 4 failed */
} lh_message_t;

/* Encoders: write one frame into out, return its length or LH_ERR_*. */
int32_t lh_console_encode_hello(uint8_t seq, const char *name, uint8_t *out, size_t out_len);
int32_t lh_console_encode_list_devices(uint8_t seq, uint8_t *out, size_t out_len);
int32_t lh_console_encode_set(uint8_t seq, const lh_set_t *cmd, uint8_t *out, size_t out_len);

/* Stream reader: push received bytes, then call next until it returns 0. Bad frames are skipped. */
typedef struct lh_console_reader lh_console_reader;
lh_console_reader *lh_console_reader_new(void);
void lh_console_reader_free(lh_console_reader *reader);
void lh_console_reader_push(lh_console_reader *reader, const uint8_t *data, size_t len);
/* Returns 1 and fills *msg when a message was available, 0 otherwise. */
int lh_console_reader_next(lh_console_reader *reader, lh_message_t *msg);
/* Entry `index` of the device list last returned by next; returns 0 if out of range. */
int lh_console_reader_device(const lh_console_reader *reader, uint8_t index, lh_device_t *out);

#ifdef __cplusplus
}
#endif

#endif /* LIGHTHUB_CONSOLE_H */
