#pragma once
#include "lvgl.h"
#include <stdbool.h>
#include <stdint.h>

// Screensaver picture sent by the phone as a baseline JPEG, kept in the "saver" partition.
bool saver_begin(uint32_t size);
bool saver_chunk(uint32_t offset, const uint8_t *data, uint32_t size);
bool saver_finish(uint32_t crc32);
// Decodes the stored picture once; NULL when none is stored or it does not decode.
const lv_image_dsc_t *saver_picture(void);
