#include "console.h"
#include "mesh.h"
#include <CommonCrypto/CommonCryptor.h>
#include <assert.h>
#include <stdio.h>
#include <string.h>

// The firmware uses mbedtls; the host test uses macOS CommonCrypto for the same AES-128 block.
void mesh_aes(const uint8_t key[16], const uint8_t in[16], uint8_t out[16])
{
    size_t moved;
    assert(CCCrypt(kCCEncrypt, kCCAlgorithmAES, kCCOptionECBMode, key, 16, NULL, in, 16, out, 16, &moved) ==
           kCCSuccess);
}

static size_t hex(const char *text, uint8_t *out)
{
    const size_t size = strlen(text) / 2;
    for (size_t i = 0; i < size; i++) {
        unsigned byte;
        assert(sscanf(text + 2 * i, "%2x", &byte) == 1);
        out[i] = byte;
    }
    return size;
}

static void same(const uint8_t *bytes, size_t size, const char *expected)
{
    uint8_t want[64];
    assert(strlen(expected) == size * 2 && hex(expected, want) == size && !memcmp(bytes, want, size));
}

static void check(Frame frame, size_t offset, const char *expected)
{
    same(frame.bytes + offset, frame.size - offset, expected);
}

// Undoes one network PDU (deobfuscate, decrypt, re-encrypt to verify the NetMIC) into its transport PDU.
static size_t open_network(const MeshNetwork *network, const uint8_t *pdu, size_t size, uint32_t seq,
                           uint16_t dst, uint8_t *transport)
{
    uint8_t encryption[16], privacy[16], pecb[16] = {0}, header[7], body[32], nonce[13] = {0}, mic[4];
    assert(pdu[0] == ((network->iv_index & 1) << 7 | mesh_k2(network->net_key, encryption, privacy)));
    const uint8_t iv[4] = {network->iv_index >> 24, network->iv_index >> 16, network->iv_index >> 8,
                           network->iv_index};
    memcpy(pecb + 5, iv, 4);
    memcpy(pecb + 9, pdu + 7, 7);
    mesh_aes(privacy, pecb, pecb);
    for (int i = 0; i < 6; i++) {
        header[1 + i] = pdu[1 + i] ^ pecb[i];
    }
    assert(header[1] == MESH_TTL && (uint32_t)(header[2] << 16 | header[3] << 8 | header[4]) == seq &&
           (header[5] << 8 | header[6]) == network->source);
    memcpy(nonce + 1, header + 1, 6);
    memcpy(nonce + 9, iv, 4);
    const size_t length = size - 7 - 4;
    memcpy(body, pdu + 7, length);
    mesh_ccm(encryption, nonce, body, length, mic, 4); // CTR is symmetric; this MIC is discarded
    uint8_t again[32];
    memcpy(again, body, length);
    mesh_ccm(encryption, nonce, again, length, mic, 4);
    assert(!memcmp(again, pdu + 7, length) && !memcmp(mic, pdu + size - 4, 4));
    assert((body[0] << 8 | body[1]) == dst);
    memcpy(transport, body + 2, length - 2);
    return length - 2;
}

static void mesh_checks(void)
{
    // Mesh Profile 1.0 §8.1.3 (k2), §8.1.6 (k4), §8.3.1 (Message #1), §8.3.16 (CCM, 4-byte MIC), §8.3.22.
    uint8_t key[16], encryption[16], privacy[16], nonce[13], data[32], mic[8];
    MeshNetwork network = {.iv_index = 0x12345678, .source = 0x1201};
    hex("7dd7364cd842ad18c17c2b820c84c3d6", network.net_key);
    const MeshProxyIdentity identity = mesh_proxy_identity(network.net_key);
    const uint16_t elements[] = {0, 0x1201};
    uint8_t advert[19];
    const char *samples[] = {"2818003ecaff672f673370", "28180100861765aefcc57b34ae608fbbc1f2c6",
                             "281802d30f7229ef04543534ae608fbbc1f2c6", "2818032c64a8cbca65bfe134ae608fbbc1f2c6"};
    for (size_t i = 0; i < sizeof(samples) / sizeof(samples[0]); ++i) {
        const size_t advert_size = hex(samples[i], advert);
        assert(mesh_proxy_matches(&identity, advert, advert_size, elements, 2));
        assert(!mesh_proxy_matches(&identity, advert, advert_size - 1, elements, 2));
        if (i == 1 || i == 3) {
            assert(!mesh_proxy_matches(&identity, advert, advert_size, elements, 1));
        }
        advert[3] ^= 1;
        assert(!mesh_proxy_matches(&identity, advert, advert_size, elements, 2));
    }
    assert(mesh_k2(network.net_key, encryption, privacy) == 0x68);
    same(encryption, 16, "0953fa93e7caac9638f58820220a398e");
    same(privacy, 16, "8b84eedec100067d670971dd2aa700cf");
    hex("3216d1509884b533248541792b877f98", key);
    assert(mesh_k4(key) == 0x38);
    hex("63964771734fbd76e3b40519d1d94a48", key);
    assert(mesh_k4(key) == 0x26);
    hex("9d6dd0e96eb25dc19a40ed9914f8f03f", key);
    hex("02000000061201000312345678", nonce);
    const size_t size = hex("800300563412", data);
    mesh_ccm(key, nonce, data, size, mic, 4);
    same(data, size, "89511bf1d1a8");
    same(mic, 4, "1c11dcef");

    uint8_t transport[16], pdu[MESH_PDU];
    const size_t length = hex("034b50057e400000010000", transport);
    assert(mesh_network_pdu(&network, true, 0, 1, 0xfffd, transport, length, pdu) == 28);
    same(pdu, 28, "68eca487516765b5e5bfdacbaf6cb7fb6bff871f035444ce83a670df");

    // Segmented access message: Sidus' 13 bytes + TransMIC need two segments with SeqZero = first SEQ.
    uint8_t app_key[16], access[16], upper[32], lower[16];
    hex("63964771734fbd76e3b40519d1d94a48", app_key);
    const size_t access_size = hex("e611028b010000001cf92cc881", access);
    uint32_t seq = 0x3129ab;
    MeshPdus pdus;
    assert(mesh_access_pdus(&network, app_key, 0x0003, &seq, access, access_size, &pdus));
    assert(pdus.count == 2 && seq == 0x3129ad && pdus.size[0] == 29 && pdus.size[1] == 22);
    for (unsigned o = 0; o < pdus.count; o++) {
        const size_t n = open_network(&network, pdus.bytes[o], pdus.size[o], 0x3129ab + o, 0x0003, lower);
        const unsigned seq_zero = 0x3129ab & 0x1fff;
        assert(lower[0] == (0xc0 | 0x26) && lower[1] == seq_zero >> 6 &&
               lower[2] == ((seq_zero & 0x3f) << 2) && lower[3] == (o << 5 | 1));
        memcpy(upper + 12 * o, lower + 4, n - 4);
    }
    uint8_t app_nonce[13] = {1, 0, 0x31, 0x29, 0xab, 0x12, 0x01, 0x00, 0x03, 0x12, 0x34, 0x56, 0x78};
    uint8_t plain[16], again[16];
    memcpy(plain, upper, access_size);
    mesh_ccm(app_key, app_nonce, plain, access_size, mic, 4);
    assert(!memcmp(plain, access, access_size));
    memcpy(again, plain, access_size);
    mesh_ccm(app_key, app_nonce, again, access_size, mic, 4);
    assert(!memcmp(again, upper, access_size) && !memcmp(mic, upper + access_size, 4));

    // Unsegmented: Godox' 11 bytes fit one PDU with SEG = 0.
    assert(mesh_access_pdus(&network, app_key, 0x0003, &seq, access, 11, &pdus) && pdus.count == 1 &&
           seq == 0x3129ae && pdus.size[0] == 29);
    assert(open_network(&network, pdus.bytes[0], pdus.size[0], 0x3129ad, 0x0003, lower) == 16 &&
           lower[0] == 0x66);
    assert(!mesh_access_pdus(&network, app_key, 0xc000, &seq, access, 11, &pdus));
    assert(!mesh_access_pdus(&network, app_key, 0x0003, &seq, access, 45, &pdus));

    uint8_t proxy[2][MESH_PROXY], sizes[2];
    assert(mesh_proxy_segments(pdus.bytes[0], 29, proxy, sizes) == 2 && sizes[0] == 20 && sizes[1] == 11);
    assert(proxy[0][0] == 0x40 && proxy[1][0] == 0xc0 && !memcmp(proxy[1] + 1, pdus.bytes[0] + 19, 10));
    assert(mesh_proxy_segments(pdus.bytes[0], 18, proxy, sizes) == 1 && sizes[0] == 19 && proxy[0][0] == 0);
}

static void mesh_brand_checks(void)
{
    // Vectors: protocol/tests/golden.txt (godox, jinbei, lumin, viltrox, sidus, nanlink cases).
    MeshNode node = {.element = 2};
    LinkState state = {0};
    Lamp lamp = {.light = {.name = "Mesh", .link = GODOX, .address = {1, 2, 3, 4, 5, 6},
                           .address_type = ADDRESS_UNKNOWN, .color_capable = true, .brightness = 50,
                           .kelvin = 5600, .hue = 359, .min_kelvin = 2700, .max_kelvin = 6500}};
    assert(light_valid(&lamp.light) && link_uses_mesh(GODOX) && !link_uses_mesh(ZHIYUN));
    set_power(&lamp, true);
    FrameList list = mesh_frames(&lamp, POWER, &node, &state);
    assert(list.count == 2);
    check(list.items[1], 0, "f01102fe00ffffffffff7f");
    check(mesh_frames(&lamp, TEMPERATURE, &node, &state).items[0], 3, "f032383200000032");
    lamp.light.color = true;
    lamp.light.brightness = 100;
    check(mesh_frames(&lamp, COLOR, &node, &state).items[0], 3, "f164670164000092");

    lamp.light.link = JINBEI;
    lamp.light.brightness = 55;
    check(mesh_frames(&lamp, POWER, &node, &state).items[0], 0, "ca5d007e0103017e");
    list = mesh_frames(&lamp, COLOR, &node, &state);
    assert(list.count == 3);
    check(list.items[0], 3, "7e3d03017e");
    check(list.items[1], 3, "7e0d050167647e");
    check(list.items[2], 3, "7e0f03377e");
    lamp.light.color = false;
    list = mesh_frames(&lamp, TEMPERATURE, &node, &state);
    assert(list.count == 3);
    check(list.items[0], 3, "7e3d03007e");
    check(list.items[1], 3, "7e0b03387e");

    lamp.light.link = LUMIN;
    lamp.light.brightness = 50;
    check(mesh_frames(&lamp, POWER, &node, &state).items[0], 0, "c086ae0d010e00");
    list = mesh_frames(&lamp, TEMPERATURE, &node, &state);
    assert(list.count == 2);
    check(list.items[0], 3, "01e015645a01");
    check(list.items[1], 3, "00f40101f600");
    lamp.light.color = true;
    list = mesh_frames(&lamp, COLOR, &node, &state);
    check(list.items[0], 3, "02670164ce00");
    check(list.items[1], 3, "00f40102f700");

    lamp.light.link = VILTROX;
    lamp.light.color = false;
    check(mesh_frames(&lamp, BRIGHTNESS, &node, &state).items[0], 0, "c00200b2643800");

    lamp.light.link = SIDUS;
    check(mesh_frames(&lamp, POWER, &node, &state).items[0], 0, "e61102e90000000000004008a1");
    check(mesh_frames(&lamp, BRIGHTNESS, &node, &state).items[0], 3, "0c000000000000007d8f");
    lamp.light.brightness = 100;
    check(mesh_frames(&lamp, TEMPERATURE, &node, &state).items[0], 3, "e101000000400123fa82");
    lamp.light.brightness = 80;
    lamp.light.color = true;
    check(mesh_frames(&lamp, COLOR, &node, &state).items[0], 3, "8b010000001cf92cc881");

    // UUID 00000000-0000-0034-0000-00300a000000: channel 0x34, light type 0, fast frames.
    lamp.light.link = NANLINK;
    lamp.light.color = false;
    lamp.light.brightness = 50;
    node.channel = 0x34;
    check(mesh_frames(&lamp, BRIGHTNESS, &node, &state).items[0], 0, "c111110020010100320034");
    check(mesh_frames(&lamp, TEMPERATURE, &node, &state).items[0], 3, "0120010315e00034");
    // UUID 00000000-0000-0012-0003-002006010000: wand (002006, version 3), channel 0x12, light type 1.
    node = (MeshNode){.element = 2, .channel = 0x12, .flags = MESH_LIGHT_TYPE | MESH_WAND};
    state.sequence = 0;
    lamp.light.brightness = 40;
    check(mesh_frames(&lamp, TEMPERATURE, &node, &state).items[0], 3, "002c00120101010b002802020115e0000001");
    lamp.light.color = true;
    lamp.light.brightness = 60;
    lamp.light.hue = 300;
    // Golden nanlink.hsi|0,0,60,300,80 with the console's fixed saturation 100 (0x64) and roll 1.
    check(mesh_frames(&lamp, COLOR, &node, &state).items[0], 3, "012c001201010108003c0301012c64");
    lamp.light.group = LIGHT_LIMIT;
    assert(!light_valid(&lamp.light));
}

int main(void)
{
    mesh_checks();
    mesh_brand_checks();

    Lamp gc = {.light = {.name = "GCA30C", .link = GC, .address = {0x49, 0x70, 1},
                         .group = 1, .color_capable = true, .brightness = 50, .kelvin = 5600,
                         .hue = 359, .min_kelvin = 2700, .max_kelvin = 6500}};
    assert(light_valid(&gc.light));
    check(light_frame(&gc, POWER, 0), 7, "7f6d3f65000649700101420001010000");
    check(light_frame(&gc, BIND, 1), 7, "7f6d3f650106fffffffe104970010100");
    set_power(&gc, true);
    check(light_frame(&gc, POWER, 1), 7, "7f6d3f65010649700101410001010000");
    check(light_frame(&gc, BRIGHTNESS, 1), 7, "7f6d3f65010649700101430001003200");
    check(light_frame(&gc, TEMPERATURE, 1), 7, "7f6d3f650106497001014600014c0000");
    gc.light.color = true;
    check(light_frame(&gc, COLOR, 1), 7, "7f6d3f650106497001014a0101676432");
    suspend_lamp(&gc);
    assert(!gc.on && gc.resume);
    set_power(&gc, false);
    assert(!resume_lamp(&gc));
    set_power(&gc, true);
    suspend_lamp(&gc);
    assert(resume_lamp(&gc) && gc.on && !gc.resume);

    Lamp ltf = {.light = {.name = "Mi150", .link = LTF, .kelvin = 5600, .brightness = 50,
                          .min_kelvin = 2700, .max_kelvin = 6500}};
    check(light_frame(&ltf, STATE, 0), 0, "00013238000064006400");
    set_power(&ltf, true);
    check(light_frame(&ltf, STATE, 0), 0, "01013238000064006400");
    ltf.light.link = LYD;
    ltf.light.address[0] = 12;
    ltf.light.group = 1;
    assert(light_valid(&ltf.light));
    check(light_frame(&ltf, STATE, 0), 7, "0215faa500001111abcd0123be890000000c0001700032");
    set_power(&ltf, false);
    check(light_frame(&ltf, STATE, 0), 7, "0215faa500001111abcd0123be890000000c0001700000");
    assert(in_scope(LYD, LTF_ONLY) && !in_scope(GC, LTF_ONLY));
    assert(in_scope(GC, GC_ONLY) && !in_scope(LTF, GC_ONLY));
    assert(in_scope(GC, ALL_BRANDS) && in_scope(LTF, ALL_BRANDS));
    ltf.light.address[0] = 0;
    assert(!light_valid(&ltf.light));

    Light found;
    assert(light_from_name(&found, "LYD_MWRGB_01", 12) && found.link == LTF && light_valid(&(Light){
        .name = "x", .link = LTF, .address = {1}, .brightness = 50, .kelvin = 5600,
        .min_kelvin = 2700, .max_kelvin = 6500}));
    assert(light_from_name(&found, "MOLUS X100", 10) && found.link == ZHIYUN && found.group == 1);
    assert(light_from_name(&found, "YN300", 5) && found.link == YONGNUO && !strcmp(found.name, "YN300"));
    assert(found.color_capable);
    assert(light_from_name(&found, "ulanzi VL120", 12) && found.color_capable);
    assert(light_from_name(&found, "BSC Link", 8) && !found.color_capable);
    assert(!light_from_name(&found, "Phone", 5));

    // Vectors: protocol/tests/golden.txt (sjty, ulanzi) and the Rust encoders (wftx, yongnuo, zhiyun).
    LinkState state = {.sequence = 1};
    Lamp elfin = {.light = {.name = "ELFIN", .link = ELFIN, .address = {0x2e, 0x2a, 0},
                            .brightness = 40, .kelvin = 5600, .min_kelvin = 2800, .max_kelvin = 6500}};
    assert(light_valid(&elfin.light));
    set_power(&elfin, true);
    FrameList list = brand_frames(&elfin, POWER, &state, 0xab);
    assert(list.count == 1);
    check(list.items[0], 0, "1107010101007e9b12dc01002a2e585446570916ab5babababababab");
    check(brand_frames(&elfin, BRIGHTNESS, &state, 0xab).items[0], 0,
          "110728010e007e9b12dc02002a2e585446570916ab8fabababababab");
    check(brand_frames(&elfin, TEMPERATURE, &state, 0xab).items[0], 0,
          "11074c010f007e9b12dc03002a2e585446570916abb4abababababab");
    check(brand_frames(&elfin, BIND, &state, 0xab).items[0], 0,
          "11070301fb007e9b12dc04002a2e585446570916ab57abababababab");

    Lamp gatt = {.light = {.name = "BSC", .link = SJTY, .address = {1, 2, 3, 4, 5, 6},
                           .address_type = ADDRESS_UNKNOWN, .brightness = 100, .kelvin = 2700,
                           .min_kelvin = 2700, .max_kelvin = 6500}};
    assert(light_valid(&gatt.light));
    set_power(&gatt, true);
    list = brand_frames(&gatt, POWER, &state, 0);
    assert(list.count == 2);
    check(list.items[1], 0, "ccf10100000000000000ff");
    check(brand_frames(&gatt, BRIGHTNESS, &state, 0).items[0], 0, "ccf36400000000000000ff");
    list = brand_frames(&gatt, TEMPERATURE, &state, 0);
    assert(list.count == 4);
    check(list.items[0], 0, "ccf40000000000000000ff");
    check(list.items[2], 0, "ccf53200000000000000ff");

    gatt.light.link = ULANZI;
    gatt.light.kelvin = 5600;
    gatt.light.brightness = 50;
    list = brand_frames(&gatt, TEMPERATURE, &state, 0);
    assert(list.count == 3);
    check(list.items[0], 0, "ffa1010202aa");
    check(list.items[1], 0, "ffa30215e0f5aa");
    check(list.items[2], 0, "ffa2013232aa");
    gatt.light.color_capable = gatt.light.color = true;
    gatt.light.hue = 359;
    list = brand_frames(&gatt, COLOR, &state, 0);
    check(list.items[0], 0, "ffa1010303aa");
    check(list.items[1], 0, "ffa403016764ccaa");
    set_power(&gatt, false);
    check(brand_frames(&gatt, POWER, &state, 0).items[0], 0, "ffa1010101aa");

    gatt.light.link = YONGNUO;
    gatt.light.brightness = 40;
    gatt.light.hue = 300;
    state.channel = 3;
    set_power(&gatt, true);
    check(brand_frames(&gatt, POWER, &state, 0).items[0], 0, "ae0106030156");
    check(brand_frames(&gatt, COLOR, &state, 0).items[0], 0, "ae070903012c6428");
    gatt.light.color = false;
    check(brand_frames(&gatt, TEMPERATURE, &state, 0).items[0], 0, "ae030a0315e028006456");
    state.decimal = true;
    check(brand_frames(&gatt, BRIGHTNESS, &state, 0).items[0], 0, "ae03090315e028a00056");

    gatt.light.link = ZHIYUN;
    gatt.light.kelvin = 5650;
    state.target = 0x8003;
    state.sequence = 0;
    list = brand_frames(&gatt, TEMPERATURE, &state, 0);
    assert(list.count == 2);
    check(list.items[0], 0, "243c0b00000101000210038001e015fda8");
    check(list.items[1], 0, "243c0d0000010200011003800100002042c2bd");
    check(zhiyun_frame(3, 0x2005, NULL, 0), 0, "243c06000001030005201aea");
    puts("Console frame and state checks passed.");
}
