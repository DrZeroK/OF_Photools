#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

enum { LIGHT_LIMIT = 12, NAME_SIZE = 40, ADDRESS_UNKNOWN = 0xff, FRAME_LIST = 4 };

// Order is stored in NVS; append only.
typedef enum { GC, LTF, LYD, PHONE_OTHER, ELFIN, SJTY, ULANZI, YONGNUO, ZHIYUN, LINK_COUNT } Link;
typedef enum { ALL_BRANDS, GC_ONLY, LTF_ONLY } Scope;
typedef enum { POWER, BRIGHTNESS, TEMPERATURE, COLOR, BIND, STATE } Change;

typedef struct {
    char name[NAME_SIZE];
    Link link;
    uint8_t address[6];
    uint8_t address_type;
    uint8_t group;
    bool color_capable;
    bool color;
    uint8_t brightness;
    uint16_t kelvin;
    uint16_t hue;
    uint16_t min_kelvin;
    uint16_t max_kelvin;
} Light;

typedef struct {
    Light light;
    bool on;
    bool resume;
} Lamp;

typedef struct {
    uint8_t bytes[31];
    size_t size;
} Frame;

typedef struct {
    Frame items[FRAME_LIST];
    size_t count;
} FrameList;

// Per-connection values learnt from the lamp (Yongnuo channel, Zhiyun target) plus a sequence.
typedef struct {
    uint8_t channel;
    bool decimal;
    uint16_t target;
    uint16_t sequence;
} LinkState;

bool in_scope(Link link, Scope scope);
// Fills link, name and defaults for an advertised lamp name; false when no brand matches.
bool light_from_name(Light *light, const char *name, size_t size);
bool link_uses_gatt(Link link);
bool light_valid(const Light *light);
void set_power(Lamp *lamp, bool on);
void suspend_lamp(Lamp *lamp);
bool resume_lamp(Lamp *lamp);
Frame light_frame(const Lamp *lamp, Change change, uint8_t sequence);
// Frames for ELFIN and the GATT brands, sent in order. ELFIN frames are advertising data.
FrameList brand_frames(const Lamp *lamp, Change change, LinkState *state, uint8_t padding);
Frame zhiyun_frame(uint16_t sequence, uint16_t command, const uint8_t *payload, size_t size);
uint16_t crc16_xmodem(const uint8_t *bytes, size_t size);
