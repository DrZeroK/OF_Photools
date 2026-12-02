#include "saver.h"
#include <stdbool.h>
#include <string.h>
#include "esp_heap_caps.h"
#include "esp_partition.h"
#include "esp_rom_crc.h"
#include "jpeg_decoder.h"
#include "misc/cache/lv_cache.h"

#define SAVER_MAX (160 * 1024)  // Same limit as SCREENSAVER_MAX in the Android ConsoleRelay.
#define SIDE_MAX 480
#define MAGIC 0x5653484cu  // "LHSV"
#define SECTOR 4096u

typedef struct {
    uint32_t magic, size, crc, reserved;
} Header;

static uint8_t *incoming;
static uint32_t expected, received;
static uint8_t *pixels;
static lv_image_dsc_t image;
static bool shown;

static const esp_partition_t *partition(void)
{
    return esp_partition_find_first(ESP_PARTITION_TYPE_DATA, ESP_PARTITION_SUBTYPE_ANY, "saver");
}

// Decodes the JPEG into a fresh RGB565 buffer and makes it the screensaver picture.
static bool show(const uint8_t *jpeg, uint32_t size)
{
    esp_jpeg_image_cfg_t config = {
        .indata = (uint8_t *)jpeg,
        .indata_size = size,
        .out_format = JPEG_IMAGE_FORMAT_RGB565,
        .out_scale = JPEG_IMAGE_SCALE_0,
    };
    esp_jpeg_image_output_t info;
    if (esp_jpeg_get_image_info(&config, &info) != ESP_OK || !info.width || !info.height ||
        info.width > SIDE_MAX || info.height > SIDE_MAX) {
        return false;
    }
    size_t bytes = (size_t)info.width * info.height * 2;
    uint8_t *out = heap_caps_malloc(bytes, MALLOC_CAP_SPIRAM);
    if (!out) {
        return false;
    }
    config.outbuf = out;
    config.outbuf_size = bytes;
    if (esp_jpeg_decode(&config, &info) != ESP_OK) {
        heap_caps_free(out);
        return false;
    }
    lv_image_cache_drop(&image);
    heap_caps_free(pixels);
    pixels = out;
    image = (lv_image_dsc_t){
        .header = {.magic = LV_IMAGE_HEADER_MAGIC, .cf = LV_COLOR_FORMAT_RGB565,
                   .w = info.width, .h = info.height, .stride = info.width * 2},
        .data_size = bytes,
        .data = pixels,
    };
    shown = true;
    return true;
}

// The header goes in last, so a power cut mid-write leaves nothing half-written to load.
static bool store(const uint8_t *jpeg, uint32_t size)
{
    const esp_partition_t *target = partition();
    Header header = {.magic = MAGIC, .size = size, .crc = esp_rom_crc32_le(0, jpeg, size)};
    size_t span = (sizeof(header) + size + SECTOR - 1) & ~(SECTOR - 1);
    return target && span <= target->size && esp_partition_erase_range(target, 0, span) == ESP_OK &&
           esp_partition_write(target, sizeof(header), jpeg, size) == ESP_OK &&
           esp_partition_write(target, 0, &header, sizeof(header)) == ESP_OK;
}

void saver_load(void)
{
    const esp_partition_t *source = partition();
    Header header;
    if (!source || esp_partition_read(source, 0, &header, sizeof(header)) != ESP_OK || header.magic != MAGIC ||
        !header.size || header.size > SAVER_MAX || sizeof(header) + header.size > source->size) {
        return;
    }
    uint8_t *jpeg = heap_caps_malloc(header.size, MALLOC_CAP_SPIRAM);
    if (jpeg && esp_partition_read(source, sizeof(header), jpeg, header.size) == ESP_OK &&
        esp_rom_crc32_le(0, jpeg, header.size) == header.crc) {
        show(jpeg, header.size);
    }
    heap_caps_free(jpeg);
}

const lv_image_dsc_t *saver_image(void)
{
    return shown ? &image : NULL;
}

uint8_t saver_receive(uint32_t total, uint32_t offset, const uint8_t *data, size_t size)
{
    if (total == 0) {
        // Erasing the header sector is enough: without its magic the stored picture is ignored.
        const esp_partition_t *target = partition();
        if (!target || esp_partition_erase_range(target, 0, SECTOR) != ESP_OK) {
            return 4;
        }
        shown = false;
        lv_image_cache_drop(&image);
        return 0;
    }
    if (total > SAVER_MAX) {
        return 3;
    }
    if (!incoming && !(incoming = heap_caps_malloc(SAVER_MAX, MALLOC_CAP_SPIRAM))) {
        return 4;
    }
    if (offset == 0) {
        expected = total;
        received = 0;
    }
    // A resent chunk may repeat bytes already held; a gap or a different picture is refused.
    if (total != expected || offset > received || size > total - offset) {
        return 4;
    }
    memcpy(incoming + offset, data, size);
    if (offset + size > received) {
        received = offset + size;
    }
    if (received < total) {
        return 0;
    }
    if (!show(incoming, total)) {
        return 3;
    }
    return store(incoming, total) ? 0 : 4;
}
