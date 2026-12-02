#include "ui_assets.h"

extern const uint8_t ink_start[] asm("_binary_card_inkee_png_start");
extern const uint8_t ink_end[] asm("_binary_card_inkee_png_end");
extern const uint8_t lyd_start[] asm("_binary_card_lyd_png_start");
extern const uint8_t lyd_end[] asm("_binary_card_lyd_png_end");

const lv_image_dsc_t *ui_brand_logo(Link link)
{
    static lv_image_dsc_t ink = {
        .header = {.magic = LV_IMAGE_HEADER_MAGIC, .cf = LV_COLOR_FORMAT_RAW_ALPHA, .w = 64, .h = 27},
        .data = ink_start,
    };
    static lv_image_dsc_t lyd = {
        .header = {.magic = LV_IMAGE_HEADER_MAGIC, .cf = LV_COLOR_FORMAT_RAW_ALPHA, .w = 64, .h = 31},
        .data = lyd_start,
    };
    if (link == GC) {
        ink.data_size = ink_end - ink_start;
        return &ink;
    }
    if (link == LTF || link == LYD) {
        lyd.data_size = lyd_end - lyd_start;
        return &lyd;
    }
    return NULL;
}
