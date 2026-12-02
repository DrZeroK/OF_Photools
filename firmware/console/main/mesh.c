#include "mesh.h"
#include <string.h>

// Mesh Profile 1.0 §3.8 (AES-CMAC, AES-CCM, k2, k4), §3.4 (network PDU, obfuscation) and §3.5
// (lower transport segmentation). tests/console_test.c checks them against the spec sample data.
static void subkey(uint8_t key[16])
{
    const uint8_t msb = key[0] & 0x80;
    for (int i = 0; i < 15; i++) {
        key[i] = (uint8_t)(key[i] << 1 | key[i + 1] >> 7);
    }
    key[15] = (uint8_t)(key[15] << 1) ^ (msb ? 0x87 : 0);
}

void mesh_cmac(const uint8_t key[16], const uint8_t *message, size_t size, uint8_t out[16])
{
    uint8_t k[16] = {0}, x[16] = {0}, block[16];
    mesh_aes(key, k, k);
    subkey(k);
    const size_t blocks = size ? (size + 15) / 16 : 1;
    const bool complete = size && size % 16 == 0;
    if (!complete) {
        subkey(k);
    }
    for (size_t b = 0; b < blocks; b++) {
        const size_t offset = b * 16, n = size - offset < 16 ? size - offset : 16;
        memset(block, 0, sizeof(block));
        if (n) {
            memcpy(block, message + offset, n);
        }
        if (b == blocks - 1) {
            if (!complete) {
                block[n] = 0x80;
            }
            for (int i = 0; i < 16; i++) {
                block[i] ^= k[i];
            }
        }
        for (int i = 0; i < 16; i++) {
            x[i] ^= block[i];
        }
        mesh_aes(key, x, x);
    }
    memcpy(out, x, 16);
}

static void keyed(const char *salt_text, const uint8_t key[16], uint8_t t[16])
{
    static const uint8_t zero[16];
    uint8_t salt[16];
    mesh_cmac(zero, (const uint8_t *)salt_text, 4, salt);
    mesh_cmac(salt, key, 16, t);
}

uint8_t mesh_k2(const uint8_t net_key[16], uint8_t encryption[16], uint8_t privacy[16])
{
    uint8_t t[16], t1[16], m[18] = {0, 1};
    keyed("smk2", net_key, t);
    mesh_cmac(t, m, 2, t1);
    memcpy(m, t1, 16);
    m[16] = 0;
    m[17] = 2;
    mesh_cmac(t, m, 18, encryption);
    memcpy(m, encryption, 16);
    m[17] = 3;
    mesh_cmac(t, m, 18, privacy);
    return t1[15] & 0x7f;
}

uint8_t mesh_k4(const uint8_t app_key[16])
{
    uint8_t t[16], out[16];
    keyed("smk4", app_key, t);
    mesh_cmac(t, (const uint8_t *)"id6\x01", 4, out);
    return out[15] & 0x3f;
}

MeshProxyIdentity mesh_proxy_identity(const uint8_t net_key[16])
{
    MeshProxyIdentity identity;
    uint8_t t[16], out[16];
    keyed("smk3", net_key, t);
    mesh_cmac(t, (const uint8_t *)"id64\x01", 5, out);
    memcpy(identity.network_id, out + 8, sizeof(identity.network_id));
    keyed("nkik", net_key, t);
    mesh_cmac(t, (const uint8_t *)"id128\x01", 6, identity.identity_key);
    return identity;
}

bool mesh_proxy_matches(const MeshProxyIdentity *identity, const uint8_t *data, size_t size,
                        const uint16_t *elements, size_t count)
{
    if (size < 3 || data[0] != 0x28 || data[1] != 0x18) {
        return false;
    }
    const uint8_t type = data[2];
    if (size == 11 && type == 0) {
        return memcmp(data + 3, identity->network_id, 8) == 0;
    }
    if (size != 19 || type < 1 || type > 3) {
        return false;
    }
    uint8_t block[16] = {0}, hash[16];
    if (type == 2) {
        memcpy(block, identity->network_id, 8);
        memcpy(block + 8, data + 11, 8);
        mesh_aes(identity->identity_key, block, hash);
        return memcmp(data + 3, hash + 8, 8) == 0;
    }
    block[5] = type == 3 ? 3 : 0;
    memcpy(block + 6, data + 11, 8);
    for (size_t i = 0; i < count; ++i) {
        const uint16_t address = elements[i];
        if (address == 0 || address > 0x7fff) {
            continue;
        }
        block[14] = (uint8_t)(address >> 8);
        block[15] = (uint8_t)address;
        mesh_aes(identity->identity_key, block, hash);
        if (memcmp(data + 3, hash + 8, 8) == 0) {
            return true;
        }
    }
    return false;
}

void mesh_ccm(const uint8_t key[16], const uint8_t nonce[13], uint8_t *data, size_t size, uint8_t *mic,
              size_t mic_size)
{
    uint8_t x[16] = {(uint8_t)((mic_size - 2) / 2 << 3 | 1)}, a[16] = {1}, s[16];
    memcpy(x + 1, nonce, 13);
    x[14] = (uint8_t)(size >> 8);
    x[15] = (uint8_t)size;
    mesh_aes(key, x, x);
    memcpy(a + 1, nonce, 13);
    for (size_t offset = 0, counter = 1; offset < size; offset += 16, counter++) {
        const size_t n = size - offset < 16 ? size - offset : 16;
        for (size_t i = 0; i < n; i++) {
            x[i] ^= data[offset + i];
        }
        mesh_aes(key, x, x);
        a[14] = (uint8_t)(counter >> 8);
        a[15] = (uint8_t)counter;
        mesh_aes(key, a, s);
        for (size_t i = 0; i < n; i++) {
            data[offset + i] ^= s[i];
        }
    }
    a[14] = a[15] = 0;
    mesh_aes(key, a, s);
    for (size_t i = 0; i < mic_size; i++) {
        mic[i] = x[i] ^ s[i];
    }
}

static void put_be(uint8_t *out, uint32_t value, int bytes)
{
    for (int i = bytes - 1; i >= 0; i--) {
        out[i] = (uint8_t)value;
        value >>= 8;
    }
}

size_t mesh_network_pdu(const MeshNetwork *network, bool control, uint8_t ttl, uint32_t seq, uint16_t dst,
                        const uint8_t *transport, size_t size, uint8_t out[MESH_PDU])
{
    const size_t mic = control ? 8 : 4;
    if (size > MESH_PDU - 9 - mic || seq > 0xffffff) {
        return 0;
    }
    uint8_t encryption[16], privacy[16], nonce[13] = {0}, pecb[16] = {0};
    out[0] = (uint8_t)((network->iv_index & 1) << 7 | mesh_k2(network->net_key, encryption, privacy));
    out[1] = (uint8_t)(control << 7 | (ttl & 0x7f));
    put_be(out + 2, seq, 3);
    put_be(out + 5, network->source, 2);
    put_be(out + 7, dst, 2);
    memcpy(out + 9, transport, size);
    memcpy(nonce + 1, out + 1, 6);
    put_be(nonce + 9, network->iv_index, 4);
    mesh_ccm(encryption, nonce, out + 7, 2 + size, out + 9 + size, mic);
    put_be(pecb + 5, network->iv_index, 4);
    memcpy(pecb + 9, out + 7, 7);
    mesh_aes(privacy, pecb, pecb);
    for (int i = 0; i < 6; i++) {
        out[1 + i] ^= pecb[i];
    }
    return 9 + size + mic;
}

bool mesh_access_pdus(const MeshNetwork *network, const uint8_t app_key[16], uint16_t dst, uint32_t *seq,
                      const uint8_t *access, size_t size, MeshPdus *out)
{
    *out = (MeshPdus){0};
    if (!size || size > MESH_SEGMENTS * 12 - 4 || !dst || dst >= 0x8000 || *seq + MESH_SEGMENTS > 0xffffff) {
        return false;
    }
    uint8_t upper[MESH_SEGMENTS * 12], nonce[13] = {1}, lower[16];
    memcpy(upper, access, size);
    put_be(nonce + 2, *seq, 3);
    put_be(nonce + 5, network->source, 2);
    put_be(nonce + 7, dst, 2);
    put_be(nonce + 9, network->iv_index, 4);
    mesh_ccm(app_key, nonce, upper, size, upper + size, 4);
    const size_t total = size + 4;
    const uint8_t aid = 0x40 | mesh_k4(app_key);
    if (total <= 15) {
        lower[0] = aid;
        memcpy(lower + 1, upper, total);
        out->size[0] = (uint8_t)mesh_network_pdu(network, false, MESH_TTL, (*seq)++, dst, lower, total + 1,
                                                 out->bytes[0]);
        out->count = 1;
        return true;
    }
    // Segments to a unicast are acknowledged by the lamp; an unacked sender may ignore the block ack.
    const unsigned last = (unsigned)(total - 1) / 12, seq_zero = *seq & 0x1fff;
    for (unsigned o = 0; o <= last; o++) {
        const size_t n = o == last ? total - 12 * o : 12;
        lower[0] = 0x80 | aid;
        lower[1] = (uint8_t)(seq_zero >> 6);
        lower[2] = (uint8_t)((seq_zero & 0x3f) << 2 | o >> 3);
        lower[3] = (uint8_t)((o & 7) << 5 | last);
        memcpy(lower + 4, upper + 12 * o, n);
        out->size[o] = (uint8_t)mesh_network_pdu(network, false, MESH_TTL, (*seq)++, dst, lower, n + 4,
                                                 out->bytes[o]);
    }
    out->count = last + 1;
    return true;
}

size_t mesh_proxy_segments(const uint8_t *pdu, size_t size, uint8_t out[2][MESH_PROXY], uint8_t sizes[2])
{
    if (size < MESH_PROXY) {
        out[0][0] = 0x00;
        memcpy(out[0] + 1, pdu, size);
        sizes[0] = (uint8_t)(size + 1);
        return 1;
    }
    out[0][0] = 0x40;
    memcpy(out[0] + 1, pdu, MESH_PROXY - 1);
    sizes[0] = MESH_PROXY;
    out[1][0] = 0xc0;
    memcpy(out[1] + 1, pdu + MESH_PROXY - 1, size - (MESH_PROXY - 1));
    sizes[1] = (uint8_t)(size - (MESH_PROXY - 1) + 1);
    return 2;
}
