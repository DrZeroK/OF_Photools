#include "console.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static void check(Frame frame, size_t offset, const char *expected)
{
    assert(strlen(expected) == (frame.size - offset) * 2);
    for (size_t i = offset; i < frame.size; i++) {
        unsigned byte;
        assert(sscanf(expected + 2 * (i - offset), "%2x", &byte) == 1);
        assert(frame.bytes[i] == byte);
    }
}

int main(void)
{
    Lamp gc = {.light = {.name = "GCA30C", .link = GC, .address = {0x49, 0x70, 1},
                         .group = 1, .color_capable = true, .brightness = 50, .kelvin = 5600,
                         .hue = 359, .min_kelvin = 2700, .max_kelvin = 6500}};
    assert(light_valid(&gc.light));
    check(light_frame(&gc, POWER, 0), 7, "7f6d3f65000649700101420001010000");
    check(light_frame(&gc, BIND, 1), 7, "7f6d3f650106fffffffe104970010100");
    set_power(&gc, true);
    check(light_frame(&gc, POWER, 1), 7, "7f6d3f65010649700101410001010000");
    check(light_frame(&gc, BRIGHTNESS, 1), 7, "7f6d3f65010649700101430001003200");
    check(light_frame(&gc, TEMPERATURE, 1), 7, "7f6d3f650106497001014600014c0000");
    gc.light.color = true;
    check(light_frame(&gc, COLOR, 1), 7, "7f6d3f650106497001014a0101676432");
    suspend_lamp(&gc);
    assert(!gc.on && gc.resume);
    set_power(&gc, false);
    assert(!resume_lamp(&gc));
    set_power(&gc, true);
    suspend_lamp(&gc);
    assert(resume_lamp(&gc) && gc.on && !gc.resume);

    Lamp ltf = {.light = {.name = "Mi150", .link = LTF, .kelvin = 5600, .brightness = 50,
                          .min_kelvin = 2700, .max_kelvin = 6500}};
    check(light_frame(&ltf, STATE, 0), 0, "00013238000064006400");
    set_power(&ltf, true);
    check(light_frame(&ltf, STATE, 0), 0, "01013238000064006400");
    ltf.light.link = LYD;
    ltf.light.address[0] = 12;
    ltf.light.group = 1;
    assert(light_valid(&ltf.light));
    check(light_frame(&ltf, STATE, 0), 7, "0215faa500001111abcd0123be890000000c0001700032");
    set_power(&ltf, false);
    check(light_frame(&ltf, STATE, 0), 7, "0215faa500001111abcd0123be890000000c0001700000");
    assert(in_scope(LYD, LTF_ONLY) && !in_scope(GC, LTF_ONLY));
    assert(in_scope(GC, GC_ONLY) && !in_scope(LTF, GC_ONLY));
    assert(in_scope(GC, ALL_BRANDS) && in_scope(LTF, ALL_BRANDS));
    ltf.light.address[0] = 0;
    assert(!light_valid(&ltf.light));

    Light found;
    assert(light_from_name(&found, "LYD_MWRGB_01", 12) && found.link == LTF && light_valid(&(Light){
        .name = "x", .link = LTF, .address = {1}, .brightness = 50, .kelvin = 5600,
        .min_kelvin = 2700, .max_kelvin = 6500}));
    assert(light_from_name(&found, "MOLUS X100", 10) && found.link == ZHIYUN && found.group == 1);
    assert(light_from_name(&found, "YN300", 5) && found.link == YONGNUO && !strcmp(found.name, "YN300"));
    assert(!light_from_name(&found, "Phone", 5));

    // Vectors: protocol/tests/golden.txt (sjty, ulanzi) and the Rust encoders (wftx, yongnuo, zhiyun).
    LinkState state = {.sequence = 1};
    Lamp elfin = {.light = {.name = "ELFIN", .link = ELFIN, .address = {0x2e, 0x2a, 0},
                            .brightness = 40, .kelvin = 5600, .min_kelvin = 2800, .max_kelvin = 6500}};
    assert(light_valid(&elfin.light));
    set_power(&elfin, true);
    FrameList list = brand_frames(&elfin, POWER, &state, 0xab);
    assert(list.count == 1);
    check(list.items[0], 0, "1107010101007e9b12dc01002a2e585446570916ab5babababababab");
    check(brand_frames(&elfin, BRIGHTNESS, &state, 0xab).items[0], 0,
          "110728010e007e9b12dc02002a2e585446570916ab8fabababababab");
    check(brand_frames(&elfin, TEMPERATURE, &state, 0xab).items[0], 0,
          "11074c010f007e9b12dc03002a2e585446570916abb4abababababab");
    check(brand_frames(&elfin, BIND, &state, 0xab).items[0], 0,
          "11070301fb007e9b12dc04002a2e585446570916ab57abababababab");

    Lamp gatt = {.light = {.name = "BSC", .link = SJTY, .address = {1, 2, 3, 4, 5, 6},
                           .address_type = ADDRESS_UNKNOWN, .brightness = 100, .kelvin = 2700,
                           .min_kelvin = 2700, .max_kelvin = 6500}};
    assert(light_valid(&gatt.light));
    set_power(&gatt, true);
    list = brand_frames(&gatt, POWER, &state, 0);
    assert(list.count == 2);
    check(list.items[1], 0, "ccf10100000000000000ff");
    check(brand_frames(&gatt, BRIGHTNESS, &state, 0).items[0], 0, "ccf36400000000000000ff");
    list = brand_frames(&gatt, TEMPERATURE, &state, 0);
    assert(list.count == 4);
    check(list.items[0], 0, "ccf40000000000000000ff");
    check(list.items[2], 0, "ccf53200000000000000ff");

    gatt.light.link = ULANZI;
    gatt.light.kelvin = 5600;
    gatt.light.brightness = 50;
    list = brand_frames(&gatt, TEMPERATURE, &state, 0);
    assert(list.count == 3);
    check(list.items[0], 0, "ffa1010202aa");
    check(list.items[1], 0, "ffa30215e0f5aa");
    check(list.items[2], 0, "ffa2013232aa");
    gatt.light.color_capable = gatt.light.color = true;
    gatt.light.hue = 359;
    list = brand_frames(&gatt, COLOR, &state, 0);
    check(list.items[0], 0, "ffa1010303aa");
    check(list.items[1], 0, "ffa403016764ccaa");
    set_power(&gatt, false);
    check(brand_frames(&gatt, POWER, &state, 0).items[0], 0, "ffa1010101aa");

    gatt.light.link = YONGNUO;
    gatt.light.brightness = 40;
    gatt.light.hue = 300;
    state.channel = 3;
    set_power(&gatt, true);
    check(brand_frames(&gatt, POWER, &state, 0).items[0], 0, "ae0106030156");
    check(brand_frames(&gatt, COLOR, &state, 0).items[0], 0, "ae070903012c6428");
    gatt.light.color = false;
    check(brand_frames(&gatt, TEMPERATURE, &state, 0).items[0], 0, "ae030a0315e028006456");
    state.decimal = true;
    check(brand_frames(&gatt, BRIGHTNESS, &state, 0).items[0], 0, "ae03090315e028a00056");

    gatt.light.link = ZHIYUN;
    gatt.light.kelvin = 5650;
    state.target = 0x8003;
    state.sequence = 0;
    list = brand_frames(&gatt, TEMPERATURE, &state, 0);
    assert(list.count == 2);
    check(list.items[0], 0, "243c0b00000101000210038001e015fda8");
    check(list.items[1], 0, "243c0d0000010200011003800100002042c2bd");
    check(zhiyun_frame(3, 0x2005, NULL, 0), 0, "243c06000001030005201aea");
    puts("Console frame and state checks passed.");
}
