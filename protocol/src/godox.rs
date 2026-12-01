//! Godox continuous lights, SIG Mesh vendor frames (opcode 0x0211F0, company 0x0211).
//!
//! 8 bytes: `cmd + 6 data bytes + CRC-8/MAXIM` (poly 0x8C, reflected).
//! - CCT 0xF0: `bri, K/100, (tint+50), 00, tint, decimal`
//! - HSI 0xF1: `bri, hue&0xFF, hue>>8, sat, 00, decimal`
//! - power 0xFE: `on?00:01, FF FF FF FF FF` (the official app sends each frame twice)

pub const SEND_OPCODE: u32 = 0x0211F0;
pub const RESPONSE_OPCODE: u32 = 0x0211F1;
pub const CMD_CCT: i32 = 0xF0;
pub const CMD_HSI: i32 = 0xF1;
pub const CMD_POWER: i32 = 0xFE;

const TABLE: [u8; 256] = {
    let mut t = [0u8; 256];
    let mut i = 0;
    while i < 256 {
        let mut c = i as u8;
        let mut j = 0;
        while j < 8 {
            c = if c & 1 != 0 { (c >> 1) ^ 0x8C } else { c >> 1 };
            j += 1;
        }
        t[i] = c;
        i += 1;
    }
    t
};

pub fn crc8(data: &[u8]) -> u8 {
    data.iter().fold(0u8, |crc, &b| TABLE[(crc ^ b) as usize])
}

fn frame(data: [i32; 7]) -> [u8; 8] {
    let mut out = [0u8; 8];
    for (o, d) in out.iter_mut().zip(data) {
        *o = d as u8;
    }
    out[7] = crc8(&out[..7]);
    out
}

/// 0 = on, 1 = off.
pub fn power(on: bool) -> [u8; 8] {
    frame([CMD_POWER, if on { 0 } else { 1 }, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF])
}

/// `brightness` 0..100, `decimal` 0..9, `kelvin` in steps of 100, `tint` −100..100.
pub fn cct(brightness: i32, decimal: i32, kelvin: i32, tint: i32) -> [u8; 8] {
    frame([CMD_CCT, brightness, kelvin / 100, tint + 50, 0, tint, decimal])
}

/// `hue` 0..359, `saturation` 0..100.
pub fn hsi(brightness: i32, decimal: i32, hue: i32, saturation: i32) -> [u8; 8] {
    frame([CMD_HSI, brightness, hue & 0xFF, ((hue as u32 >> 8) & 0xFF) as i32, saturation, 0, decimal])
}

/// 0..1000 brightness → (whole percent, 0.1 % digit).
pub fn brightness_pair(brightness: i32, fractional: bool) -> (i32, i32) {
    let tenths = if fractional { brightness } else { (brightness / 10) * 10 };
    (tenths / 10, tenths % 10)
}
