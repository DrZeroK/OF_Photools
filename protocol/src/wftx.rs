//! ELFIN (智能精灵, `com.warpfuture.wfiot`) WFTX phone broadcast frame, 24 bytes:
//!
//! ```text
//! 0  "WFTX"          4  PID (3 B, BE)      7  SEQ
//! 8  PRODUCT_ID (4)  12 TAG (2 B, BE)      14 LEN (≤ 8)   15 VALUE
//! .. CHK = (PID bytes + TAG bytes + LEN + ΣVALUE) & 0xFF   .. random padding to 24 bytes
//! ```
//! Carried as: bytes 0..15 a 128-bit service UUID, 16..17 a 16-bit service-data UUID, 18..23 its data.
//! Source: LightLink 6.0.1 `WftxAdvertiser`; not yet checked against an official-app air capture.

use crate::{round_div, InvalidArgument, Result};
use alloc::format;
use alloc::string::String;

pub const FRAME_SIZE: usize = 24;
const MAGIC: [u8; 4] = *b"WFTX";
/// LightLink's built-in PID (model `9B7E`).
pub const DEFAULT_PID: i32 = 0x2E2A00;
pub const PRODUCT_ID_9B7E: [u8; 4] = [0xDC, 0x12, 0x9B, 0x7E];
pub const TAG_SWITCH: i32 = 0x0001;
pub const TAG_SCENE: i32 = 0x0004;
pub const TAG_BRIGHTNESS: i32 = 0x000E;
pub const TAG_CCT: i32 = 0x000F;
pub const TAG_PAIR: i32 = 0x00FB;
pub const PAIR_VALUE: u8 = 0x03;
/// The CCT tag carries 0..100 %, linear over 2800–6500 K (0 = warmest).
pub const MIN_KELVIN: i32 = 2800;
pub const MAX_KELVIN: i32 = 6500;

pub type Frame = [u8; FRAME_SIZE];

/// `fill` supplies the random padding bytes (the platform's RNG; the Kotlin code uses `Random.Default`).
pub fn encode(pid: i32, seq: i32, tag: i32, value: &[u8], product_id: &[u8; 4], fill: impl FnMut() -> u8) -> Result<Frame> {
    if value.len() > 8 {
        return Err(InvalidArgument("VALUE is at most 8 bytes"));
    }
    Ok(encode_unchecked(pid, seq, tag, value, product_id, fill))
}

fn encode_unchecked(pid: i32, seq: i32, tag: i32, value: &[u8], product_id: &[u8; 4], mut fill: impl FnMut() -> u8) -> Frame {
    let mut out = [0u8; FRAME_SIZE];
    out[..4].copy_from_slice(&MAGIC);
    out[4] = (pid >> 16) as u8;
    out[5] = (pid >> 8) as u8;
    out[6] = pid as u8;
    out[7] = seq as u8;
    out[8..12].copy_from_slice(product_id);
    out[12] = (tag >> 8) as u8;
    out[13] = tag as u8;
    out[14] = value.len() as u8;
    out[15..15 + value.len()].copy_from_slice(value);
    let sum: u32 = out[4..7].iter().chain(&out[12..15]).chain(value).map(|&b| b as u32).sum();
    out[15 + value.len()] = sum as u8;
    for b in &mut out[16 + value.len()..] {
        *b = fill();
    }
    out
}

pub fn power(pid: i32, seq: i32, on: bool, fill: impl FnMut() -> u8) -> Frame {
    encode_unchecked(pid, seq, TAG_SWITCH, &[on as u8], &PRODUCT_ID_9B7E, fill)
}

/// `percent` 1..100 (clamped to 1; zero brightness is expressed by switching off).
pub fn brightness(pid: i32, seq: i32, percent: i32, fill: impl FnMut() -> u8) -> Frame {
    encode_unchecked(pid, seq, TAG_BRIGHTNESS, &[percent.clamp(1, 100) as u8], &PRODUCT_ID_9B7E, fill)
}

pub fn cct(pid: i32, seq: i32, kelvin: i32, fill: impl FnMut() -> u8) -> Frame {
    encode_unchecked(pid, seq, TAG_CCT, &[cct_percent(kelvin) as u8], &PRODUCT_ID_9B7E, fill)
}

pub fn pair(pid: i32, seq: i32, fill: impl FnMut() -> u8) -> Frame {
    encode_unchecked(pid, seq, TAG_PAIR, &[PAIR_VALUE], &PRODUCT_ID_9B7E, fill)
}

pub fn cct_percent(kelvin: i32) -> i32 {
    let x = (kelvin.clamp(MIN_KELVIN, MAX_KELVIN) - MIN_KELVIN) as i64;
    round_div(x * 100, (MAX_KELVIN - MIN_KELVIN) as i64) as i32
}

/// Bytes 0..15, read big-endian as the 128-bit service UUID.
pub fn service_uuid_bytes(frame: &Frame) -> [u8; 16] {
    let mut out = [0u8; 16];
    out.copy_from_slice(&frame[..16]);
    out
}

pub fn service_data_uuid16(frame: &Frame) -> u16 {
    u16::from_be_bytes([frame[16], frame[17]])
}

pub fn service_data(frame: &Frame) -> [u8; 6] {
    let mut out = [0u8; 6];
    out.copy_from_slice(&frame[18..]);
    out
}

pub fn pid_from_hex(text: &str) -> Option<i32> {
    let t = text.trim();
    if t.chars().count() != 6 {
        return None;
    }
    i32::from_str_radix(t, 16).ok()
}

pub fn pid_to_hex(pid: i32) -> String {
    format!("{:06X}", pid & 0xFFFFFF)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn helpers_match_encode() {
        let zero = || 0u8;
        assert_eq!(power(DEFAULT_PID, 1, true, zero), encode(DEFAULT_PID, 1, TAG_SWITCH, &[1], &PRODUCT_ID_9B7E, zero).unwrap());
        assert_eq!(brightness(DEFAULT_PID, 2, 0, zero), encode(DEFAULT_PID, 2, TAG_BRIGHTNESS, &[1], &PRODUCT_ID_9B7E, zero).unwrap());
        assert_eq!(cct(DEFAULT_PID, 3, 6500, zero), encode(DEFAULT_PID, 3, TAG_CCT, &[100], &PRODUCT_ID_9B7E, zero).unwrap());
        assert_eq!(pair(DEFAULT_PID, 4, zero), encode(DEFAULT_PID, 4, TAG_PAIR, &[3], &PRODUCT_ID_9B7E, zero).unwrap());
        let f = encode(DEFAULT_PID, 0, TAG_SWITCH, &[1], &PRODUCT_ID_9B7E, || 0xAB).unwrap();
        assert!(f[17..].iter().all(|&b| b == 0xAB));
    }
}
