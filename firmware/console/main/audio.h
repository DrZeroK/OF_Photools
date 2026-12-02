#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/** ES8311 + I2S, wired like Waveshare's 06_I2SCodec: 16 kHz mono 16-bit. */
bool audio_init(void);
void audio_set_volume(int percent);

/** Queues one BOOT-key sound: the uploaded custom clip when selected and present, else Ciallo. */
void audio_play_boot(bool custom);

/** Custom sound upload into the `sound` partition (raw 16 kHz mono s16le PCM). */
bool audio_store_begin(uint32_t size);
bool audio_store_chunk(uint32_t offset, const uint8_t *data, uint32_t size);
bool audio_store_finish(uint32_t crc32);
bool audio_custom_ready(void);
