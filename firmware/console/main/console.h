#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

enum { LIGHT_LIMIT = 12, NAME_SIZE = 28 };

typedef enum { GC, LTF, LYD, PHONE_OTHER } Link;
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

bool in_scope(Link link, Scope scope);
bool light_valid(const Light *light);
void set_power(Lamp *lamp, bool on);
void suspend_lamp(Lamp *lamp);
bool resume_lamp(Lamp *lamp);
Frame light_frame(const Lamp *lamp, Change change, uint8_t sequence);
