//! Lumin / Lumin+ lights, SIG Mesh vendor opcode 0xAE86C0.
//! Payload `cmd + data... + checksum(LE16)`; the checksum is the plain sum of the preceding bytes.

use alloc::vec::Vec;

pub const SEND_OPCODE: u32 = 0xAE86C0;
pub const COMPANY: u16 = 0xAE86;
pub const OPCODE_BYTE: u8 = 0xC0;

fn packet(body: &[i32]) -> Vec<u8> {
    let sum: i32 = body.iter().sum();
    let mut out: Vec<u8> = body.iter().map(|&b| b as u8).collect();
    out.push((sum & 0xFF) as u8);
    out.push(((sum >> 8) & 0xFF) as u8);
    out
}

pub fn power(on: bool) -> Vec<u8> {
    packet(&[0x0D, on as i32])
}

pub fn cct(kelvin: i32, tint: i32) -> Vec<u8> {
    packet(&[0x01, kelvin & 0xFF, (kelvin >> 8) & 0xFF, (tint + 100).clamp(0, 200)])
}

pub fn hsi(hue: i32, saturation: i32) -> Vec<u8> {
    packet(&[0x02, hue & 0xFF, (hue >> 8) & 0xFF, saturation.clamp(0, 100)])
}

/// `brightness` 0..1000 (the frame's ×10 scale); `mode` 0 brightness / 1 CCT / 2 HSI.
pub fn brightness(brightness: i32, mode: i32) -> Vec<u8> {
    packet(&[0x00, brightness & 0xFF, (brightness >> 8) & 0xFF, mode])
}
