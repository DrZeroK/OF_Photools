#include "console.h"
#include <string.h>

bool in_scope(Link link, Scope scope)
{
    return scope == ALL_BRANDS || (scope == GC_ONLY && link == GC) ||
           (scope == LTF_ONLY && (link == LTF || link == LYD));
}

bool light_valid(const Light *light)
{
    if (!light->name[0] || !memchr(light->name, '\0', sizeof(light->name)) ||
        light->brightness < 1 || light->brightness > 100 ||
        light->kelvin < 2700 || light->kelvin > 6500 || light->hue > 359 ||
        (light->color && !light->color_capable)) {
        return false;
    }
    switch (light->link) {
    case GC:
        return light->group >= 1 && light->group <= 8 &&
               memcmp(light->address, "\xff\xff\xff", 3) != 0;
    case LTF:
        return light->address_type <= 1;
    case LYD:
        return light->address[0] >= 1 && light->address[0] <= 100 && light->group < 6;
    case PHONE_OTHER:
        return false;
    }
    return false;
}

void set_power(Lamp *lamp, bool on)
{
    lamp->on = on;
    lamp->resume = false;
}

void suspend_lamp(Lamp *lamp)
{
    lamp->resume = lamp->on;
    lamp->on = false;
}

bool resume_lamp(Lamp *lamp)
{
    if (!lamp->resume) {
        return false;
    }
    set_power(lamp, true);
    return true;
}

// These frames mirror protocol/src/{gcsync,ltf,lyd}.rs and are checked against Rust golden vectors.
static Frame gc_frame(const Lamp *lamp, Change change, uint8_t sequence)
{
    const Light *light = &lamp->light;
    Frame frame = {{2, 1, 6, 19, 0xff, 0x4e, 0, 0x7f, 0x6d, 0x3f, 0x65, sequence, 6}, 23};
    uint8_t *target = frame.bytes + 13;
    memcpy(target, light->address, 3);
    target[3] = light->group;
    uint8_t *command = target + 4;
    command[2] = 1;
    switch (change) {
    case BIND:
        memset(target, 0xff, 3);
        target[3] = 0xfe;
        command[0] = 0x10;
        memcpy(command + 1, light->address, 3);
        command[4] = light->group;
        break;
    case BRIGHTNESS:
        if (!light->color) {
            command[0] = 0x43;
            command[4] = light->brightness;
            break;
        }
        // Brightness is part of the HSI frame while in color mode.
        __attribute__((fallthrough));
    case COLOR:
        command[0] = 0x4a;
        command[1] = light->hue >> 8;
        command[3] = light->hue;
        command[4] = 100;
        command[5] = light->brightness;
        break;
    case TEMPERATURE:
        command[0] = 0x46;
        command[3] = (light->kelvin - 2700 + 19) / 38;
        break;
    default:
        command[0] = lamp->on ? 0x41 : 0x42;
        command[3] = 1;
        break;
    }
    return frame;
}

Frame light_frame(const Lamp *lamp, Change change, uint8_t sequence)
{
    const Light *light = &lamp->light;
    if (light->link == GC) {
        return gc_frame(lamp, change, sequence);
    }
    if (light->link == LTF) {
        return (Frame){{lamp->on ? (light->color ? 2 : 1) : 0, 1, light->brightness,
                        light->kelvin / 100, light->hue, light->hue >> 8, 100, 0, 100, 0}, 10};
    }
    Frame frame = {{2, 1, 6, 26, 0xff, 0xff, 0xff, 2, 0x15, 0xfa, 0xa5, 0, 0,
                    0x11, 0x11, 0xab, 0xcd, 1, 0x23, 0xbe, 0x89}, 30};
    uint16_t major = light->group;
    uint16_t minor = (light->kelvin + 50) / 100 * 512;
    if (light->color) {
        major |= 0x8000 | (100 << 8);
        minor = light->hue;
    }
    frame.bytes[24] = light->address[0];
    frame.bytes[25] = major >> 8;
    frame.bytes[26] = major;
    frame.bytes[27] = minor >> 8;
    frame.bytes[28] = minor;
    frame.bytes[29] = lamp->on ? light->brightness : 0;
    return frame;
}
