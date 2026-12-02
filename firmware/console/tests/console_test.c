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
                         .hue = 359}};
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

    Lamp ltf = {.light = {.name = "Mi150", .link = LTF, .kelvin = 5600, .brightness = 50}};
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
    puts("Console frame and state checks passed.");
}
