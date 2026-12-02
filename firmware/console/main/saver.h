#pragma once
#include <stddef.h>
#include <stdint.h>
#include "lvgl.h"

// Screensaver picture sent from the phone (0x08 frames, see docs/console-protocol.md).

// Reads the stored picture at boot, if there is one.
void saver_load(void);
// The picture to show, or NULL for the text screensaver.
const lv_image_dsc_t *saver_image(void);
// Takes one chunk; returns the Ack status (0 ok, 3 not a usable picture, 4 failed, resend).
// total == 0 removes the picture. Call with the display lock held: a finished picture replaces the old one.
uint8_t saver_receive(uint32_t total, uint32_t offset, const uint8_t *data, size_t size);
