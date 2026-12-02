/* Host tool. Feed sorted, unique decimal code points on standard input.
 * LVGL limits one font's bitmap to 1 MB, so split large sets into parts chained by FALLBACK. */
#include <ft2build.h>
#include FT_FREETYPE_H
#include FT_MULTIPLE_MASTERS_H
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>

typedef struct {
    unsigned offset, advance, width, height;
    int x, y;
} Glyph;

int main(int argc, char **argv)
{
    if (argc != 5 && argc != 6) {
        fputs("Expected FONT SIZE WEIGHT NAME [FALLBACK] and code points on stdin.\n", stderr);
        return 1;
    }
    const char *name = argv[4];
    unsigned size = strtoul(argv[2], NULL, 10), weight = strtoul(argv[3], NULL, 10);
    FT_Library library;
    FT_Face face;
    if (FT_Init_FreeType(&library) || FT_New_Face(library, argv[1], 0, &face) ||
        FT_Set_Pixel_Sizes(face, 0, size)) {
        fputs("Unable to load font at requested size.\n", stderr);
        return 1;
    }
    // Weight 0 selects a static font file; otherwise the font must be variable with a weight axis.
    FT_Fixed axis = (FT_Fixed)weight << 16;
    if (weight && FT_Set_Var_Design_Coordinates(face, 1, &axis)) {
        fputs("Expected a variable font with a weight axis.\n", stderr);
        return 1;
    }
    enum { CAPACITY = 8192 };
    static unsigned codes[CAPACITY];
    static Glyph glyphs[CAPACITY];
    unsigned count = 0, code, bytes = 0;
    printf("static const uint8_t %s_bits[] = {\n", name);
    while (scanf("%u", &code) == 1) {
        assert(count < CAPACITY && (!count || codes[count - 1] < code));
        if (!FT_Get_Char_Index(face, code) || FT_Load_Char(face, code, FT_LOAD_RENDER)) {
            fprintf(stderr, "Skipping U+%04X, not in the font\n", code);
            continue;
        }
        const FT_GlyphSlot slot = face->glyph;
        const FT_Bitmap *bmp = &slot->bitmap;
        assert(bmp->pixel_mode == FT_PIXEL_MODE_GRAY && bmp->pitch >= 0);
        codes[count] = code;
        glyphs[count++] = (Glyph){bytes, slot->advance.x / 4, bmp->width, bmp->rows,
                                  slot->bitmap_left, slot->bitmap_top - (int)bmp->rows};
        unsigned packed = 0, position = 0;
        for (unsigned row = 0; row < bmp->rows; row++) {
            for (unsigned col = 0; col < bmp->width; col++) {
                unsigned value = bmp->buffer[row * bmp->pitch + col] >> 4;
                if (position++ % 2 == 0) {
                    packed = value << 4;
                } else {
                    printf("%s0x%02x,", bytes++ % 16 == 0 ? "\n    " : " ", packed | value);
                }
            }
        }
        if (position % 2) {
            printf("%s0x%02x,", bytes++ % 16 == 0 ? "\n    " : " ", packed);
        }
    }
    // lv_font_fmt_txt_glyph_dsc_t.bitmap_index has 20 bits.
    assert(count && codes[count - 1] - codes[0] < 65535 && bytes < (1u << 20));
    printf("\n};\n\nstatic const lv_font_fmt_txt_glyph_dsc_t %s_glyphs[] = {\n    {0},\n", name);
    for (unsigned i = 0; i < count; i++) {
        Glyph g = glyphs[i];
        printf("    {.bitmap_index = %u, .adv_w = %u, .box_w = %u, .box_h = %u, .ofs_x = %d, .ofs_y = %d}, /* U+%04X */\n",
               g.offset, g.advance, g.width, g.height, g.x, g.y, codes[i]);
    }
    printf("};\n\nstatic const uint16_t %s_unicode[] = {", name);
    for (unsigned i = 0; i < count; i++) {
        printf("%s0x%04x,", i % 12 == 0 ? "\n    " : " ", codes[i] - codes[0]);
    }
    printf("\n};\n\nstatic const lv_font_fmt_txt_cmap_t %s_map = {\n", name);
    printf("    .range_start = %u, .range_length = %u, .glyph_id_start = 1,\n",
           codes[0], codes[count - 1] - codes[0] + 1);
    printf("    .unicode_list = %s_unicode, .list_length = %u, .type = LV_FONT_FMT_TXT_CMAP_SPARSE_TINY,\n", name, count);
    printf("};\n\nstatic const lv_font_fmt_txt_dsc_t %s_data = {\n", name);
    printf("    .glyph_bitmap = %s_bits, .glyph_dsc = %s_glyphs, .cmaps = &%s_map,\n", name, name, name);
    printf("    .cmap_num = 1, .bpp = 4, .bitmap_format = LV_FONT_FMT_TXT_PLAIN,\n};\n\n");
    printf("const lv_font_t %s = {\n", name);
    printf("    .get_glyph_dsc = lv_font_get_glyph_dsc_fmt_txt, .get_glyph_bitmap = lv_font_get_bitmap_fmt_txt,\n");
    printf("    .line_height = %u, .base_line = %u, .static_bitmap = 1,\n", size * 5 / 4, size / 5);
    // The last part falls back to Montserrat, which supplies the LV_SYMBOL icons at the same size.
    if (argc == 6) {
        printf("    .dsc = &%s_data, .fallback = &%s,\n};\n\n", name, argv[5]);
    } else {
        printf("    .dsc = &%s_data, .fallback = &lv_font_montserrat_%u,\n};\n\n", name, size);
    }
    FT_Done_Face(face);
    FT_Done_FreeType(library);
    return 0;
}
