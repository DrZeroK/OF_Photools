#include "console.h"
#include <string.h>

bool in_scope(Link link, Scope scope)
{
    return scope == ALL_BRANDS || (scope == GC_ONLY && link == GC) ||
           (scope == LTF_ONLY && (link == LTF || link == LYD));
}

static bool starts(const char *name, size_t size, const char *prefix)
{
    size_t length = strlen(prefix);
    return size >= length && memcmp(name, prefix, length) == 0;
}

bool light_from_name(Light *light, const char *name, size_t size)
{
    // Prefixes match the app's BleClient.scanByName tokens per driver.
    static const struct {
        const char *prefix;
        Link link;
    } brands[] = {
        {"LTF_MWRGB", LTF}, {"LYD_MWRGB", LTF}, {"BSC", SJTY}, {"BF", SJTY}, {"ulanzi", ULANZI},
        {"yongnuo", YONGNUO}, {"YN", YONGNUO}, {"PL103", ZHIYUN}, {"PL105", ZHIYUN},
        {"MOLUS", ZHIYUN}, {"ZHIYUN", ZHIYUN},
    };
    while (size && *name == ' ') {
        name++;
        size--;
    }
    for (size_t i = 0; i < sizeof(brands) / sizeof(brands[0]); i++) {
        if (!starts(name, size, brands[i].prefix)) {
            continue;
        }
        *light = (Light){.link = brands[i].link, .brightness = 50, .kelvin = 5600,
                         .min_kelvin = 2700, .max_kelvin = 6500};
        for (size_t j = 0; j < size && j < NAME_SIZE - 1; j++) {
            light->name[j] = name[j] >= 32 && name[j] <= 126 ? name[j] : '?';
            // MOLUS X100 / PL105 uses the fixed control address 0x8003 when the allocator is silent.
            if (j + 4 <= size && !memcmp(name + j, "X100", 4)) {
                light->group = 1;
            }
        }
        light->group |= starts(name, size, "PL105");
        return true;
    }
    return false;
}

bool link_uses_gatt(Link link)
{
    return link == LTF || link == SJTY || link == ULANZI || link == YONGNUO || link == ZHIYUN;
}

static bool has_address(const Light *light, size_t size)
{
    static const uint8_t zero[6];
    return memcmp(light->address, zero, size) != 0;
}

bool light_valid(const Light *light)
{
    if (!light->name[0] || !memchr(light->name, '\0', sizeof(light->name)) ||
        light->brightness < 1 || light->brightness > 100 ||
        light->min_kelvin < 1000 || light->max_kelvin > 20000 || light->min_kelvin > light->max_kelvin ||
        light->kelvin < light->min_kelvin || light->kelvin > light->max_kelvin || light->hue > 359 ||
        (light->color && !light->color_capable)) {
        return false;
    }
    switch (light->link) {
    case GC:
        return light->group >= 1 && light->group <= 8 && light->min_kelvin >= 2700 &&
               light->max_kelvin <= 6500 && memcmp(light->address, "\xff\xff\xff", 3) != 0;
    case LYD:
        return light->address[0] >= 1 && light->address[0] <= 100 && light->group < 6 &&
               light->max_kelvin <= 9900;
    case ELFIN:
        return has_address(light, 3);
    case LTF:
    case SJTY:
    case ULANZI:
    case YONGNUO:
    case ZHIYUN:
        return (light->address_type <= 1 || light->address_type == ADDRESS_UNKNOWN) &&
               has_address(light, 6);
    default:
        return false;
    }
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

// The rest mirrors protocol/src/{wftx,sjty,ulanzi,yongnuo,zhiyun}.rs; tests/console_test.c holds
// vectors from protocol/tests/golden.txt and the Rust encoders.
uint16_t crc16_xmodem(const uint8_t *bytes, size_t size)
{
    uint16_t value = 0;
    while (size--) {
        value ^= (uint16_t)*bytes++ << 8;
        for (int bit = 0; bit < 8; bit++) {
            value = (value << 1) ^ ((value & 0x8000) ? 0x1021 : 0);
        }
    }
    return value;
}

static void add(FrameList *list, const uint8_t *bytes, size_t size)
{
    if (list->count < FRAME_LIST) {
        Frame *frame = &list->items[list->count++];
        memcpy(frame->bytes, bytes, size);
        frame->size = size;
    }
}

static void elfin(FrameList *list, const Light *light, uint8_t sequence, uint16_t tag, uint8_t value,
                  uint8_t padding)
{
    uint8_t wftx[24] = {'W', 'F', 'T', 'X', light->address[0], light->address[1], light->address[2],
                        sequence, 0xdc, 0x12, 0x9b, 0x7e, tag >> 8, tag, 1, value};
    wftx[16] = wftx[4] + wftx[5] + wftx[6] + wftx[12] + wftx[13] + wftx[14] + value;
    for (size_t i = 17; i < sizeof(wftx); i++) {
        wftx[i] = padding;
    }
    // shortcut: UUID and service data in one legacy packet, as the app does; LightLink uses a scan response.
    uint8_t advert[28] = {17, 0x07};
    for (int i = 0; i < 16; i++) {
        advert[2 + i] = wftx[15 - i];
    }
    advert[18] = 9;
    advert[19] = 0x16;
    advert[20] = wftx[17];
    advert[21] = wftx[16];
    memcpy(advert + 22, wftx + 18, 6);
    add(list, advert, sizeof(advert));
}

static void sjty(FrameList *list, uint8_t command, uint8_t value)
{
    const uint8_t frame[11] = {0xcc, command, value, 0, 0, 0, 0, 0, 0, 0, 0xff};
    // The app writes each frame twice, 100 ms apart.
    add(list, frame, sizeof(frame));
    add(list, frame, sizeof(frame));
}

static void ulanzi(FrameList *list, uint8_t opcode, const uint8_t *payload, uint8_t size)
{
    uint8_t frame[10] = {0xff, opcode, size};
    uint8_t sum = 0;
    for (uint8_t i = 0; i < size; i++) {
        frame[3 + i] = payload[i];
        sum += payload[i];
    }
    frame[3 + size] = sum;
    frame[4 + size] = 0xaa;
    add(list, frame, size + 5u);
}

Frame zhiyun_frame(uint16_t sequence, uint16_t command, const uint8_t *payload, size_t size)
{
    Frame frame = {{0x24, 0x3c, 6 + size, 0, 0x00, 0x01, sequence, sequence >> 8, command, command >> 8},
                   12 + size};
    memcpy(frame.bytes + 10, payload, size);
    uint16_t crc = crc16_xmodem(frame.bytes + 4, 6 + size);
    frame.bytes[10 + size] = crc;
    frame.bytes[11 + size] = crc >> 8;
    return frame;
}

static void zhiyun(FrameList *list, LinkState *state, bool brightness, unsigned value)
{
    uint8_t payload[7] = {state->target, state->target >> 8, 1};
    if (brightness) {
        float percent = value;
        memcpy(payload + 3, &percent, sizeof(percent));
    } else {
        payload[3] = value;
        payload[4] = value >> 8;
    }
    Frame frame = zhiyun_frame(++state->sequence, brightness ? 0x1001 : 0x1002, payload, brightness ? 7 : 5);
    add(list, frame.bytes, frame.size);
}

static unsigned zhiyun_kelvin(unsigned kelvin)
{
    unsigned steps = kelvin / 100, rest = kelvin % 100;
    steps += rest > 50 || (rest == 50 && (steps & 1));
    kelvin = steps * 100;
    return kelvin < 2700 ? 2700 : kelvin > 6500 ? 6500 : kelvin;
}

FrameList brand_frames(const Lamp *lamp, Change change, LinkState *state, uint8_t padding)
{
    const Light *light = &lamp->light;
    FrameList list = {0};
    const uint8_t percent = lamp->on ? light->brightness : 0;
    const unsigned span = light->max_kelvin > light->min_kelvin ? light->max_kelvin - light->min_kelvin : 1;
    switch (light->link) {
    case ELFIN: {
        const unsigned kelvin = light->kelvin < 2800 ? 2800 : light->kelvin > 6500 ? 6500 : light->kelvin;
        const uint8_t sequence = state->sequence++;
        if (change == BIND) {
            elfin(&list, light, sequence, 0x00fb, 3, padding);
        } else if (change == BRIGHTNESS) {
            elfin(&list, light, sequence, 0x000e, light->brightness, padding);
        } else if (change == TEMPERATURE) {
            elfin(&list, light, sequence, 0x000f, ((kelvin - 2800) * 200 + 3700) / 7400, padding);
        } else if (change == POWER) {
            elfin(&list, light, sequence, 0x0001, lamp->on, padding);
        }
        break;
    }
    case SJTY:
        if (change == POWER) {
            sjty(&list, 0xf1, lamp->on);
        } else if (change == BRIGHTNESS) {
            sjty(&list, 0xf3, light->brightness);
        } else if (change == TEMPERATURE) {
            sjty(&list, 0xf4, (light->kelvin - light->min_kelvin) * 100 / span);
            sjty(&list, 0xf5, 50);
        }
        break;
    case ULANZI: {
        const uint8_t mode = light->color ? 3 : 2;
        if (change == POWER) {
            const uint8_t off = !lamp->on;
            ulanzi(&list, 0xa1, &off, 1);
            break;
        }
        if (change != BRIGHTNESS && change != TEMPERATURE && change != COLOR) {
            break;
        }
        ulanzi(&list, 0xa1, &mode, 1);
        if (change == COLOR) {
            const uint8_t hsi[] = {light->hue >> 8, light->hue, 100};
            ulanzi(&list, 0xa4, hsi, sizeof(hsi));
        } else if (change == TEMPERATURE) {
            const uint8_t cct[] = {light->kelvin >> 8, light->kelvin};
            ulanzi(&list, 0xa3, cct, sizeof(cct));
        }
        ulanzi(&list, 0xa2, &light->brightness, 1);
        break;
    }
    case YONGNUO: {
        const uint8_t channel = state->channel ? state->channel : 1;
        if (change == POWER) {
            const uint8_t frame[] = {0xae, 0x01, 0x06, channel, lamp->on, 0x56};
            add(&list, frame, sizeof(frame));
        } else if (light->color && (change == BRIGHTNESS || change == COLOR)) {
            // The app's HSI frame has no 0x56 trailer; kept byte-exact.
            const uint8_t frame[] = {0xae, 0x07, 0x09, channel, light->hue >> 8, light->hue, 100,
                                     light->brightness};
            add(&list, frame, sizeof(frame));
        } else if (change == BRIGHTNESS || change == TEMPERATURE) {
            uint8_t frame[] = {0xae, 0x03, 0x0a, channel, light->kelvin >> 8, light->kelvin,
                               light->brightness, 0x00, 0x64, 0x56};
            if (state->decimal) {
                frame[2] = 0x09;
                frame[7] = 0xa0;
                frame[8] = 0;
            }
            add(&list, frame, sizeof(frame));
        }
        break;
    }
    case ZHIYUN:
        if (change == TEMPERATURE || (change == POWER && percent)) {
            zhiyun(&list, state, false, zhiyun_kelvin(light->kelvin));
        }
        if (change == POWER || change == BRIGHTNESS || change == TEMPERATURE) {
            zhiyun(&list, state, true, percent);
        }
        break;
    default:
        break;
    }
    return list;
}
