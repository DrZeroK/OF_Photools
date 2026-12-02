#pragma once
#include "console.h"

bool radio_start(void);
bool radio_ready(void);
int radio_scan(Light results[], size_t capacity);
bool radio_connect(const Light *light);
void radio_release_lights(void);
bool radio_send(const Lamp *lamp, Change change);
bool radio_camera_connect(bool pair);
bool radio_camera_trigger(bool video);
