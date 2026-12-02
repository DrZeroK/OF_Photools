#pragma once
#include "console.h"

// Fits the largest DeviceList the app sends: 1 + 12 × (8 + 38-byte name) = 553 bytes.
enum { RELAY_PAYLOAD = 640 };

typedef struct {
    uint8_t type;
    uint8_t seq;
    uint16_t size;
    uint8_t data[RELAY_PAYLOAD];
} RelayMessage;

bool relay_register(void);
bool relay_set_active(bool active);
bool relay_connected(void);
bool relay_passkey(uint32_t *passkey);
bool relay_receive(RelayMessage *message, unsigned timeout_ms);
bool relay_send(uint8_t type, uint8_t sequence, const uint8_t *data, uint16_t size);
