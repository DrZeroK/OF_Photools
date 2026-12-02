#pragma once
#include "console.h"

typedef struct {
    uint8_t type;
    uint8_t seq;
    uint16_t size;
    uint8_t data[512];
} RelayMessage;

bool relay_register(void);
bool relay_set_active(bool active);
bool relay_connected(void);
bool relay_passkey(uint32_t *passkey);
bool relay_receive(RelayMessage *message, unsigned timeout_ms);
bool relay_send(uint8_t type, uint8_t sequence, const uint8_t *data, uint16_t size);
