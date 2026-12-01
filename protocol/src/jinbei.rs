//! Jinbei LED lights, SIG Mesh vendor opcode 0x005DCA. Payload `7E cmd len data... 7E`, `len = data + 2`.

use alloc::vec;
use alloc::vec::Vec;

pub const SEND_OPCODE: u32 = 0x005DCA;
pub const COMPANY: u16 = 0x005D;
pub const OPCODE_BYTE: u8 = 0xCA;
pub const MODE_CCT: i32 = 0;
pub const MODE_HSI: i32 = 1;

fn packet(command: i32, data: &[i32]) -> Vec<u8> {
    let mut out = vec![0x7E, command as u8, (data.len() + 2) as u8];
    out.extend(data.iter().map(|&d| d as u8));
    out.push(0x7E);
    out
}

pub fn power(on: bool) -> Vec<u8> {
    if on {
        packet(0x01, &[1])
    } else {
        packet(0x03, &[1])
    }
}

/// `percent` 0..100.
pub fn brightness(percent: i32) -> Vec<u8> {
    packet(0x0F, &[percent.clamp(0, 100)])
}

pub fn cct(kelvin: i32) -> Vec<u8> {
    packet(0x0B, &[kelvin.clamp(1000, 20000) / 100])
}

/// `tint` −10..10.
pub fn tint(tint: i32) -> Vec<u8> {
    packet(0x13, &[tint.clamp(-10, 10) + 10])
}

pub fn hsi(hue: i32, saturation: i32) -> Vec<u8> {
    packet(0x0D, &[(hue >> 8) & 0xFF, hue & 0xFF, saturation.clamp(0, 100)])
}

pub fn mode(mode: i32) -> Vec<u8> {
    packet(0x3D, &[mode])
}
