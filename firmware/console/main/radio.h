#pragma once
#include "console.h"
#include "mesh.h"

// Replaces the SIG Mesh credentials of the synced lamps (Light.group indexes `nodes`) and saves them.
bool radio_mesh_set(const MeshNetwork *network, const MeshNode nodes[LIGHT_LIMIT]);

bool radio_start(void);
bool radio_ready(void);
void radio_retry_mesh(void);
int radio_scan(Link link, Light results[], size_t capacity);
bool radio_connect(const Light *light);
void radio_release_lights(void);
bool radio_send(const Lamp *lamp, Change change);
bool radio_camera_connect(bool pair);
bool radio_camera_trigger(bool video);
