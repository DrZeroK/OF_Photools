/*
 * C smoke test of lighthub_console.h against liblighthub_protocol_capi.a.
 * Checks that the header's structs match the library (a misplaced field changes the bytes)
 * and that a frame split across pushes still decodes.
 */
#include "lighthub_console.h"

#include <stdio.h>
#include <string.h>

static int failures = 0;

#define CHECK(cond)                                                    \
    do {                                                               \
        if (!(cond)) {                                                 \
            fprintf(stderr, "%s:%d: CHECK(%s) failed\n", __FILE__, __LINE__, #cond); \
            failures++;                                                \
        }                                                              \
    } while (0)

int main(void) {
    uint8_t buf[LH_CONSOLE_MAX_FRAME];

    /* Set{handle 1, brightness 500}, seq 9: bytes computed independently (CRC-16/XMODEM in Python). */
    static const uint8_t expected[] = {
        0x4c, 0x48, 0x01, 0x05, 0x09, 0x0c, 0x00,             /* LH, v1, Set, seq 9, length 12 */
        0x01, 0x00, 0x02, 0x00, 0xf4, 0x01,                   /* handle 1, mask, power, brightness 500 */
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x1d, 0x80,       /* kelvin, hue, sat, effect, CRC */
    };
    lh_set_t set = {0};
    set.handle = 1;
    set.mask = LH_SET_BRIGHTNESS;
    set.brightness = 500;
    int32_t n = lh_console_encode_set(9, &set, buf, sizeof buf);
    CHECK(n == (int32_t)sizeof expected);
    CHECK(n > 0 && memcmp(buf, expected, sizeof expected) == 0);
    CHECK(lh_console_encode_set(9, &set, buf, 5) == LH_ERR_TOO_SMALL);
    CHECK(lh_console_encode_set(9, NULL, buf, sizeof buf) == LH_ERR_INVALID);

    /* Hello + ListDevices, fed back through a reader one byte at a time. */
    uint8_t stream[2 * LH_CONSOLE_MAX_FRAME];
    int32_t a = lh_console_encode_hello(1, "灯控台", stream, sizeof stream);
    int32_t b = lh_console_encode_list_devices(2, stream + a, sizeof stream - (size_t)a);
    CHECK(a > 0 && b > 0);

    lh_console_reader *reader = lh_console_reader_new();
    lh_message_t msg;
    int got = 0;
    for (int32_t i = 0; i < a + b; i++) {
        lh_console_reader_push(reader, stream + i, 1);
        while (lh_console_reader_next(reader, &msg)) {
            if (got == 0) {
                CHECK(msg.type == LH_MSG_HELLO && msg.seq == 1 && msg.role == 1);
                CHECK(strcmp(msg.name, "灯控台") == 0);
            } else {
                CHECK(msg.type == LH_MSG_LIST_DEVICES && msg.seq == 2);
            }
            got++;
        }
    }
    CHECK(got == 2);
    lh_device_t device;
    CHECK(lh_console_reader_device(reader, 0, &device) == 0);
    lh_console_reader_free(reader);

    if (failures == 0) printf("console C smoke test: ok\n");
    return failures == 0 ? 0 : 1;
}
