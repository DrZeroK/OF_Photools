#include "audio.h"
#include "bsp/esp-bsp.h"
#include "driver/i2s_std.h"
#include "esp_codec_dev.h"
#include "esp_codec_dev_defaults.h"
#include "esp_heap_caps.h"
#include "esp_log.h"
#include "esp_partition.h"
#include "esp_rom_crc.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs.h"
#include <string.h>

enum { SECTOR = 4096 };
static const char *TAG = "audio";

extern const uint8_t ciallo_start[] asm("_binary_ciallo_pcm_start");
extern const uint8_t ciallo_end[] asm("_binary_ciallo_pcm_end");

static esp_codec_dev_handle_t codec;
static i2s_chan_handle_t tx;
static TaskHandle_t player;
static int volume = 70;
static uint8_t *scratch;
static bool custom_loaded;
static uint32_t custom_size;
// Upload state, mirroring the saver partition.
static const esp_partition_t *area;
static uint32_t expected, received, erased;

typedef struct {
    uint32_t size;
    uint32_t crc;
} Stored;

static const esp_partition_t *partition(void)
{
    if (!area) {
        area = esp_partition_find_first(ESP_PARTITION_TYPE_DATA, 0x40, "sound");
    }
    return area;
}

static bool remember(const Stored *stored)
{
    nvs_handle_t handle;
    if (nvs_open("console", NVS_READWRITE, &handle) != ESP_OK) {
        return false;
    }
    const esp_err_t err = nvs_set_blob(handle, "sound_info", stored, sizeof(*stored));
    const bool ok = err == ESP_OK && nvs_commit(handle) == ESP_OK;
    nvs_close(handle);
    return ok;
}

bool audio_custom_ready(void)
{
    if (custom_loaded) {
        return custom_size > 0;
    }
    custom_loaded = true;
    Stored stored;
    size_t length = sizeof(stored);
    nvs_handle_t handle;
    bool found = false;
    if (nvs_open("console", NVS_READONLY, &handle) == ESP_OK) {
        found = nvs_get_blob(handle, "sound_info", &stored, &length) == ESP_OK && length == sizeof(stored);
        nvs_close(handle);
    }
    if (found && partition() && stored.size >= SECTOR && stored.size <= partition()->size) {
        custom_size = stored.size;
    }
    return custom_size > 0;
}

bool audio_store_begin(uint32_t size)
{
    expected = received = erased = 0;
    if (!partition() || size < SECTOR || size > partition()->size || size % 2) {
        return false;
    }
    custom_size = 0;
    custom_loaded = true;
    expected = size;
    return true;
}

bool audio_store_chunk(uint32_t offset, const uint8_t *data, uint32_t size)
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

bool audio_store_finish(uint32_t crc32)
{
    const uint32_t size = expected;
    expected = 0;
    if (!size || received != size || stored_crc(size) != crc32) {
        return false;
    }
    const Stored stored = {size, crc32};
    if (!remember(&stored)) {
        return false;
    }
    custom_size = size;
    custom_loaded = true;
    return true;
}

static void play_embedded(void)
{
    esp_codec_dev_write(codec, (void *)ciallo_start, (int)(ciallo_end - ciallo_start));
}

static void play_custom(void)
{
    for (uint32_t offset = 0; offset < custom_size; offset += SECTOR) {
        const uint32_t part = custom_size - offset < SECTOR ? custom_size - offset : SECTOR;
        if (esp_partition_read(partition(), offset, scratch, part) != ESP_OK) {
            return;
        }
        esp_codec_dev_write(codec, scratch, (int)part);
    }
}

static void player_task(void *arg)
{
    (void)arg;
    for (;;) {
        const uint32_t request = ulTaskNotifyTake(pdFALSE, portMAX_DELAY);
        if (!codec) {
            continue;
        }
        if (request == 2 && audio_custom_ready()) {
            play_custom();
        } else {
            play_embedded();
        }
    }
}

void audio_play_boot(bool custom)
{
    if (player) {
        // 1 = Ciallo, 2 = the uploaded clip; a newer press replaces a pending one.
        xTaskNotify(player, custom ? 2 : 1, eSetValueWithOverwrite);
    }
}

void audio_set_volume(int percent)
{
    volume = percent < 0 ? 0 : percent > 100 ? 100 : percent;
    if (codec) {
        esp_codec_dev_set_out_vol(codec, volume);
    }
}

bool audio_init(void)
{
    // Waveshare 06_I2SCodec: 16 kHz, mono, 16-bit PCM from the ES8311.
    const i2s_chan_config_t chan = I2S_CHANNEL_DEFAULT_CONFIG(I2S_NUM_0, I2S_ROLE_MASTER);
    if (i2s_new_channel(&chan, &tx, NULL) != ESP_OK) {
        ESP_LOGE(TAG, "i2s channel failed");
        return false;
    }
    const i2s_std_config_t std = {
        .clk_cfg = I2S_STD_CLK_DEFAULT_CONFIG(16000),
        .slot_cfg = I2S_STD_PHILIPS_SLOT_DEFAULT_CONFIG(I2S_DATA_BIT_WIDTH_16BIT, I2S_SLOT_MODE_MONO),
        .gpio_cfg = {
            .mclk = BSP_I2S_MCLK, .bclk = BSP_I2S_SCLK, .ws = BSP_I2S_LCLK,
            .dout = BSP_I2S_DOUT, .din = BSP_I2S_DSIN,
            .invert_flags = {.mclk_inv = false, .bclk_inv = false, .ws_inv = false},
        },
    };
    if (i2s_channel_init_std_mode(tx, &std) != ESP_OK || i2s_channel_enable(tx) != ESP_OK) {
        ESP_LOGE(TAG, "i2s std mode failed");
        return false;
    }
    audio_codec_i2s_cfg_t i2s_cfg = {.port = I2S_NUM_0, .tx_handle = tx, .rx_handle = NULL};
    const audio_codec_data_if_t *data_if = audio_codec_new_i2s_data(&i2s_cfg);
    audio_codec_i2c_cfg_t i2c_cfg = {.addr = ES8311_CODEC_DEFAULT_ADDR, .bus_handle = bsp_i2c_get_handle()};
    const audio_codec_ctrl_if_t *ctrl_if = i2c_cfg.bus_handle ? audio_codec_new_i2c_ctrl(&i2c_cfg) : NULL;
    const audio_codec_gpio_if_t *gpio_if = audio_codec_new_gpio();
    es8311_codec_cfg_t es = {
        .ctrl_if = ctrl_if, .gpio_if = gpio_if, .codec_mode = ESP_CODEC_DEV_WORK_MODE_DAC,
        .pa_pin = BSP_POWER_AMP_IO, .pa_reverted = false, .master_mode = false, .use_mclk = true,
        .mclk_div = 256,
    };
    const audio_codec_if_t *es_if = data_if && ctrl_if && gpio_if ? es8311_codec_new(&es) : NULL;
    esp_codec_dev_cfg_t dev_cfg = {.dev_type = ESP_CODEC_DEV_TYPE_OUT, .codec_if = es_if, .data_if = data_if};
    codec = es_if ? esp_codec_dev_new(&dev_cfg) : NULL;
    esp_codec_dev_sample_info_t fs = {.sample_rate = 16000, .channel = 1, .bits_per_sample = 16};
    if (!codec || esp_codec_dev_open(codec, &fs) != 0) {
        ESP_LOGE(TAG, "ES8311 open failed");
        codec = NULL;
        return false;
    }
    esp_codec_dev_set_out_vol(codec, volume);
    scratch = heap_caps_malloc(SECTOR, MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
    if (!scratch || xTaskCreate(player_task, "sound", 4096, NULL, 5, &player) != pdPASS) {
        player = NULL;
        ESP_LOGE(TAG, "sound task failed");
        return false;
    }
    ESP_LOGI(TAG, "ES8311 ready, volume %d", volume);
    return true;
}
