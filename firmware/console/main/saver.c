#include "saver.h"
#include "esp_heap_caps.h"
#include "esp_log.h"
#include "esp_partition.h"
#include "esp_rom_crc.h"
#include "jpeg_decoder.h"
#include "nvs.h"
#include <string.h>

enum { WIDTH = 368, HEIGHT = 448, SECTOR = 4096 };

typedef struct {
    uint32_t size;
    uint32_t crc;
} Stored;

static const esp_partition_t *area;
static uint32_t expected, received, erased;
static lv_image_dsc_t picture;
static uint8_t *pixels;
static bool loaded;

static const esp_partition_t *partition(void)
{
    if (!area) {
        area = esp_partition_find_first(ESP_PARTITION_TYPE_DATA, 0x40, "saver");
    }
    return area;
}

static bool remember(const Stored *stored)
{
    nvs_handle_t handle;
    if (nvs_open("console", NVS_READWRITE, &handle) != ESP_OK) {
        return false;
    }
    esp_err_t err = stored ? nvs_set_blob(handle, "saver_img", stored, sizeof(*stored))
                           : nvs_erase_key(handle, "saver_img");
    bool ok = (err == ESP_OK || (!stored && err == ESP_ERR_NVS_NOT_FOUND)) && nvs_commit(handle) == ESP_OK;
    nvs_close(handle);
    return ok;
}

bool saver_begin(uint32_t size)
{
    expected = received = erased = 0;
    if (!partition() || !size || size > partition()->size) {
        return false;
    }
    // Forget the old picture first so a half-written partition is never decoded.
    remember(NULL);
    loaded = false;
    expected = size;
    return true;
}

bool saver_chunk(uint32_t offset, const uint8_t *data, uint32_t size)
{
    if (!expected || offset != received || size > expected - received) {
        return false;
    }
    while (erased < offset + size) {
        if (esp_partition_erase_range(partition(), erased, SECTOR) != ESP_OK) {
            return false;
        }
        erased += SECTOR;
    }
    if (esp_partition_write(partition(), offset, data, size) != ESP_OK) {
        return false;
    }
    received += size;
    return true;
}

static uint32_t stored_crc(uint32_t size)
{
    uint8_t buffer[512];
    uint32_t crc = 0;
    for (uint32_t offset = 0; offset < size; offset += sizeof(buffer)) {
        uint32_t part = size - offset < sizeof(buffer) ? size - offset : sizeof(buffer);
        if (esp_partition_read(partition(), offset, buffer, part) != ESP_OK) {
            return ~crc;
        }
        crc = esp_rom_crc32_le(crc, buffer, part);
    }
    return crc;
}

bool saver_finish(uint32_t crc32)
{
    const uint32_t size = expected;
    expected = 0;
    if (!size || received != size || stored_crc(size) != crc32) {
        return false;
    }
    const Stored stored = {size, crc32};
    loaded = false;
    return remember(&stored) && saver_picture() != NULL;
}

const lv_image_dsc_t *saver_picture(void)
{
    if (loaded) {
        return pixels ? &picture : NULL;
    }
    loaded = true;
    Stored stored;
    size_t length = sizeof(stored);
    nvs_handle_t handle;
    bool found = false;
    if (nvs_open("console", NVS_READONLY, &handle) == ESP_OK) {
        found = nvs_get_blob(handle, "saver_img", &stored, &length) == ESP_OK && length == sizeof(stored);
        nvs_close(handle);
    }
    if (!found || !partition() || stored.size > partition()->size || stored_crc(stored.size) != stored.crc) {
        return NULL;
    }
    const void *jpeg;
    esp_partition_mmap_handle_t map;
    if (esp_partition_mmap(partition(), 0, stored.size, ESP_PARTITION_MMAP_DATA, &jpeg, &map) != ESP_OK) {
        return NULL;
    }
    if (!pixels) {
        pixels = heap_caps_malloc(WIDTH * HEIGHT * 2, MALLOC_CAP_SPIRAM);
    }
    esp_jpeg_image_cfg_t config = {
        .indata = (uint8_t *)jpeg, .indata_size = stored.size, .outbuf = pixels,
        .outbuf_size = WIDTH * HEIGHT * 2, .out_format = JPEG_IMAGE_FORMAT_RGB565,
        .out_scale = JPEG_IMAGE_SCALE_0,
    };
    esp_jpeg_image_output_t output;
    bool ok = pixels && esp_jpeg_get_image_info(&config, &output) == ESP_OK &&
              output.width <= WIDTH && output.height <= HEIGHT &&
              esp_jpeg_decode(&config, &output) == ESP_OK;
    esp_partition_munmap(map);
    if (!ok) {
        ESP_LOGW("saver", "picture does not decode");
        heap_caps_free(pixels);
        pixels = NULL;
        return NULL;
    }
    picture = (lv_image_dsc_t){
        .header = {.magic = LV_IMAGE_HEADER_MAGIC, .cf = LV_COLOR_FORMAT_RGB565,
                   .w = output.width, .h = output.height, .stride = output.width * 2},
        .data = pixels, .data_size = output.width * output.height * 2,
    };
    return &picture;
}
