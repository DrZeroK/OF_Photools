#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

// SIG Mesh (Mesh Profile 1.0) network and lower transport for a proxy client that only sends
// unacknowledged vendor access messages. Pure code: the platform supplies one AES-128 block.
enum { MESH_SEGMENTS = 4, MESH_PDU = 29, MESH_PROXY = 20, MESH_TTL = 7 };

typedef struct {
    uint8_t net_key[16];
    uint32_t iv_index;
    uint16_t source;
} MeshNetwork;

typedef struct {
    uint8_t network_id[8];
    uint8_t identity_key[16];
} MeshProxyIdentity;

typedef struct {
    uint8_t bytes[MESH_SEGMENTS][MESH_PDU];
    uint8_t size[MESH_SEGMENTS];
    size_t count;
} MeshPdus;

void mesh_aes(const uint8_t key[16], const uint8_t in[16], uint8_t out[16]);
void mesh_cmac(const uint8_t key[16], const uint8_t *message, size_t size, uint8_t out[16]);
uint8_t mesh_k2(const uint8_t net_key[16], uint8_t encryption[16], uint8_t privacy[16]);
uint8_t mesh_k4(const uint8_t app_key[16]);
MeshProxyIdentity mesh_proxy_identity(const uint8_t net_key[16]);
bool mesh_proxy_matches(const MeshProxyIdentity *identity, const uint8_t *data, size_t size,
                        const uint16_t *elements, size_t count);
// AES-CCM with a 13-byte nonce and no additional data; encrypts in place.
void mesh_ccm(const uint8_t key[16], const uint8_t nonce[13], uint8_t *data, size_t size, uint8_t *mic,
              size_t mic_size);
size_t mesh_network_pdu(const MeshNetwork *network, bool control, uint8_t ttl, uint32_t seq, uint16_t dst,
                        const uint8_t *transport, size_t size, uint8_t out[MESH_PDU]);
// Encrypts `access` (opcode + parameters, up to 44 bytes) with the AppKey and builds one network
// PDU per lower transport segment; each PDU takes the next sequence number from *seq.
bool mesh_access_pdus(const MeshNetwork *network, const uint8_t app_key[16], uint16_t dst, uint32_t *seq,
                      const uint8_t *access, size_t size, MeshPdus *out);
// Proxy PDUs (type Network) for an ATT payload of MESH_PROXY bytes; returns the count (1 or 2).
size_t mesh_proxy_segments(const uint8_t *pdu, size_t size, uint8_t out[2][MESH_PROXY], uint8_t sizes[2]);
