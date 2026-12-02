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
        // Ulanzi and Yongnuo lamps found by scan are RGB, as the Android scan assumes too.
        *light = (Light){.link = brands[i].link, .brightness = 50, .kelvin = 5600,
                         .min_kelvin = 2700, .max_kelvin = 6500,
                         .color_capable = brands[i].link == ULANZI || brands[i].link == YONGNUO};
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

bool link_uses_mesh(Link link)
{
    return link >= NANLINK && link <= SIDUS;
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
    case NANLINK:
    case GODOX:
    case JINBEI:
    case LUMIN:
    case VILTROX:
    case SIDUS:
        return (light->address_type <= 1 || light->address_type == ADDRESS_UNKNOWN) &&
               has_address(light, 6) && light->group < LIGHT_LIMIT;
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

// SIG Mesh vendor payloads mirror protocol/src/{nanlink,godox,jinbei,lumin,viltrox,sidus}.rs; the opcode
// byte is `opcode | 0xC0` followed by the company identifier, as the app's Nordic library sends it.
static void vendor(FrameList *list, uint8_t opcode, uint16_t company, const uint8_t *params, size_t size)
{
    uint8_t access[sizeof(((Frame *)0)->bytes)] = {opcode | 0xc0, company, company >> 8};
    memcpy(access + 3, params, size);
    add(list, access, size + 3);
}

static void godox(FrameList *list, const uint8_t data[7])
{
    uint8_t frame[8], crc = 0;
    memcpy(frame, data, 7);
    for (int i = 0; i < 7; i++) {
        crc ^= frame[i];
        for (int bit = 0; bit < 8; bit++) {
            crc = (crc & 1) ? (crc >> 1) ^ 0x8c : crc >> 1;
        }
    }
    frame[7] = crc;
    vendor(list, 0xf0, 0x0211, frame, sizeof(frame));
}

static void jinbei(FrameList *list, uint8_t command, const uint8_t *data, uint8_t size)
{
    uint8_t frame[8] = {0x7e, command, size + 2};
    memcpy(frame + 3, data, size);
    frame[3 + size] = 0x7e;
    vendor(list, 0xca, 0x005d, frame, size + 4u);
}

static void lumin(FrameList *list, uint8_t command, uint16_t value, uint8_t last)
{
    uint8_t frame[6] = {command, value, value >> 8, last};
    const unsigned sum = command + (value & 0xff) + (value >> 8) + last;
    frame[4] = sum;
    frame[5] = sum >> 8;
    vendor(list, 0xc0, 0xae86, frame, sizeof(frame));
}

// Sidus packs LSB-first bit fields into 80 bits; fields[] alternate value and width.
static void sidus(FrameList *list, const uint16_t *fields, size_t count)
{
    uint8_t frame[10] = {0};
    unsigned position = 0;
    for (size_t i = 0; i + 1 < count; i += 2) {
        for (unsigned bit = 0; bit < fields[i + 1]; bit++, position++) {
            if (position < 80 && (fields[i] >> bit & 1)) {
                frame[position / 8] |= 1u << position % 8;
            }
        }
    }
    for (int i = 1; i < 10; i++) {
        frame[0] += frame[i];
    }
    vendor(list, 0x26, 0x0211, frame, sizeof(frame));
}

static void nanlink(FrameList *list, const MeshNode *node, uint8_t roll, const uint8_t *tail, size_t size,
                    bool fast)
{
    const uint8_t type = (node->flags & MESH_LIGHT_TYPE) << 3;
    uint8_t frame[24] = {roll & 7, 0x24 | type, node->channel >> 8, node->channel, 1, 1, 1};
    if (fast) {
        frame[1] = 0x20 | type | (node->flags & MESH_WAND ? 0x40 : 0);
        frame[2] = 1;
    }
    // Fast frames start their tail at the option byte, standard ones after the model byte.
    const size_t head = fast ? 3 : 7;
    memcpy(frame + head, tail, size);
    vendor(list, 0xc1, 0x1111, frame, head + size);
}

static void nanlink_fast(FrameList *list, const MeshNode *node, uint8_t roll, uint8_t option, uint16_t value,
                         uint16_t mode)
{
    const uint16_t address = node->flags & MESH_WAND ? mode : node->channel;
    const uint8_t tail[] = {option, value >> 8, value, address >> 8, address};
    nanlink(list, node, roll, tail, sizeof(tail), true);
}

FrameList mesh_frames(const Lamp *lamp, Change change, const MeshNode *node, LinkState *state)
{
    const Light *light = &lamp->light;
    FrameList list = {0};
    const uint8_t percent = lamp->on ? light->brightness : 0, bright = light->brightness;
    const uint16_t kelvin = light->kelvin, hue = light->hue;
    const bool level = change == BRIGHTNESS || change == TEMPERATURE || change == COLOR;
    switch (light->link) {
    case NANLINK: {
        const uint8_t roll = state->sequence++;
        if (node->flags & MESH_WAND) {
            const uint8_t hsi[] = {8, 0, percent, 0x03, 0x01, hue >> 8, hue, 100};
            const uint8_t cct[] = {0x0b, 0, percent, 0x02, 0x02, 1, kelvin >> 8, kelvin, 0, 0, 1};
            if (light->color && change != TEMPERATURE) {
                nanlink(&list, node, roll, hsi, sizeof(hsi), false);
            } else if (!light->color && change != COLOR) {
                nanlink(&list, node, roll, cct, sizeof(cct), false);
            }
        } else if (change == POWER || change == BRIGHTNESS) {
            nanlink_fast(&list, node, roll, 0x01, percent, 0x0202);
        } else if (change == TEMPERATURE) {
            nanlink_fast(&list, node, roll, 0x03, kelvin, 0x0202);
        }
        break;
    }
    case GODOX: {
        const uint8_t power[7] = {0xfe, !lamp->on, 0xff, 0xff, 0xff, 0xff, 0xff};
        const uint16_t k = kelvin / 100 * 100;
        const uint8_t hsi[7] = {0xf1, bright, hue, hue >> 8, 100, 0, 0};
        const uint8_t cct[7] = {0xf0, bright, k / 100, 50, 0, 0, 0};
        if (change == POWER) {
            // The official app sends each power frame twice.
            godox(&list, power);
            godox(&list, power);
        } else if (level) {
            godox(&list, light->color ? hsi : cct);
        }
        break;
    }
    case JINBEI: {
        const uint8_t one = 1, cct_mode = 0, hsi_mode = 1, k = kelvin / 100;
        const uint8_t hsi[] = {hue >> 8, hue, 100};
        if (change == POWER) {
            jinbei(&list, lamp->on ? 0x01 : 0x03, &one, 1);
            break;
        }
        if (change == TEMPERATURE) {
            if (light->color_capable) {
                jinbei(&list, 0x3d, &cct_mode, 1);
            }
            jinbei(&list, 0x0b, &k, 1);
        } else if (change == COLOR) {
            jinbei(&list, 0x3d, &hsi_mode, 1);
            jinbei(&list, 0x0d, hsi, sizeof(hsi));
        }
        if (level) {
            jinbei(&list, 0x0f, &bright, 1);
        }
        break;
    }
    case LUMIN: {
        const uint8_t mode = light->color ? 2 : light->min_kelvin < light->max_kelvin ? 1 : 0;
        if (change == POWER) {
            const uint8_t frame[] = {0x0d, lamp->on, 0x0d + lamp->on, 0};
            vendor(&list, 0xc0, 0xae86, frame, sizeof(frame));
        } else if (change == TEMPERATURE) {
            lumin(&list, 0x01, kelvin, 100);
        } else if (change == COLOR) {
            lumin(&list, 0x02, hue, 100);
        }
        if (level) {
            lumin(&list, 0x00, bright * 10u, mode);
        }
        break;
    }
    case VILTROX:
        if (change == POWER || change == BRIGHTNESS || change == TEMPERATURE) {
            const uint16_t k = kelvin < 2500 ? 2500 : kelvin > 8500 ? 8500 : kelvin;
            const uint8_t frame[] = {(lamp->on ? 0x80 : 0) | bright, 100, k / 100, 0};
            vendor(&list, 0xc0, 0x0002, frame, sizeof(frame));
        }
        break;
    case SIDUS: {
        const uint16_t intensity = bright * 10u, k = kelvin > 10000 ? 10000 : kelvin;
        if (change == POWER) {
            const uint16_t fields[] = {0, 8, 0, 20, 0, 20, 0, 8, 0, 3, 0, 3, lamp->on, 2, 8, 8, 33, 7, 1, 1};
            sidus(&list, fields, sizeof(fields) / sizeof(fields[0]));
        } else if (change == BRIGHTNESS) {
            const uint16_t fields[] = {0, 8, 0, 20, 0, 20, 0, 13, 0, 1, intensity, 10, 15, 7, 1, 1};
            sidus(&list, fields, sizeof(fields) / sizeof(fields[0]));
        } else if (change == TEMPERATURE) {
            // App defaults: green-magenta 100 (neutral, written as 10), sleep mode 1.
            const uint16_t fields[] = {0, 8, 1, 1, 0, 20, 0, 13, 0, 1, 0, 1, 0, 1, 10, 7, k / 10, 10,
                                       intensity, 10, 2, 7, 1, 1};
            sidus(&list, fields, sizeof(fields) / sizeof(fields[0]));
        } else if (change == COLOR) {
            const uint16_t fields[] = {0, 8, 1, 1, 0, 19, 0, 1, 0, 1, 0, 1, 0, 7, 5600 / 50, 8, 100, 7,
                                       hue, 9, intensity, 10, 1, 7, 1, 1};
            sidus(&list, fields, sizeof(fields) / sizeof(fields[0]));
        }
        break;
    }
    default:
        break;
    }
    return list;
}
