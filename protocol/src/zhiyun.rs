//! Zhiyun ZYLink control frames (ZY Vega 1.1.7 `ZYLightControllPacket`).
//!
//! GATT service FEE9, 20-byte packets. Frame:
//! `24 3C | bodyLen(LE16) | type(LE16) | seq(LE16) | cmd(LE16) | payload | crc(LE16)`,
//! `bodyLen = 6 + payload`, type request 0x0100 / reply 0x0001,
//! crc = CRC-16/CCITT (poly 0x1021, init 0) over `type ..= payload`.
//! Payload `target(LE16) + valid flag [+ value]`: brightness f32 LE percent, temperature u16 LE kelvin.

use alloc::string::{String, ToString};
use alloc::vec;
use alloc::vec::Vec;

pub const HEADER_0: u8 = 0x24;
pub const HEADER_1: u8 = 0x3C;
pub const TYPE_REQUEST: i32 = 0x0100;
pub const TYPE_REPLY: i32 = 0x0001;
pub const CMD_BRIGHTNESS: i32 = 0x1001;
pub const CMD_TEMPERATURE: i32 = 0x1002;
pub const CMD_DEVICE_INFO: i32 = 0x2003;
pub const CMD_DEVICE_ID: i32 = 0x2005;
pub const MIN_KELVIN: i32 = 2700;
pub const MAX_KELVIN: i32 = 6500;
pub const KELVIN_STEP: i32 = 100;
/// MOLUS X100 skips the ZYLink allocator; its address is fixed.
pub const FALLBACK_TARGET_X100: i32 = 0x8003;
pub const MIN_BODY: usize = 6;
pub const MAX_BODY: usize = 1024;
pub const PRODUCT_CODES: [&str; 2] = ["PL103", "PL105"];

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Frame {
    pub frame_type: i32,
    pub sequence: i32,
    pub command: i32,
    pub payload: Vec<u8>,
}

pub fn crc16(bytes: &[u8]) -> u16 {
    let mut r: u16 = 0;
    for &b in bytes {
        r ^= (b as u16) << 8;
        for _ in 0..8 {
            r = if r & 0x8000 != 0 { (r << 1) ^ 0x1021 } else { r << 1 };
        }
    }
    r
}

pub fn put_le16(out: &mut [u8], offset: usize, value: i32) {
    out[offset] = value as u8;
    out[offset + 1] = (value >> 8) as u8;
}

pub fn le16(bytes: &[u8], offset: usize) -> i32 {
    bytes[offset] as i32 | (bytes[offset + 1] as i32) << 8
}

pub fn put_float_le(out: &mut [u8], offset: usize, value: f64) {
    out[offset..offset + 4].copy_from_slice(&(value as f32).to_bits().to_le_bytes());
}

pub fn float_le(bytes: &[u8], offset: usize) -> f64 {
    f32::from_bits(u32::from_le_bytes([bytes[offset], bytes[offset + 1], bytes[offset + 2], bytes[offset + 3]])) as f64
}

pub fn encode(sequence: i32, command: i32, payload: &[u8]) -> Vec<u8> {
    let body = MIN_BODY + payload.len();
    let mut out = vec![0u8; 4 + body + 2];
    out[0] = HEADER_0;
    out[1] = HEADER_1;
    put_le16(&mut out, 2, body as i32);
    put_le16(&mut out, 4, TYPE_REQUEST);
    put_le16(&mut out, 6, sequence & 0xFFFF);
    put_le16(&mut out, 8, command);
    out[10..10 + payload.len()].copy_from_slice(payload);
    let end = out.len() - 2;
    let crc = crc16(&out[4..end]);
    put_le16(&mut out, end, crc as i32);
    out
}

pub fn query_device_info(sequence: i32) -> Vec<u8> {
    encode(sequence, CMD_DEVICE_INFO, &[])
}

pub fn query_device_id(sequence: i32) -> Vec<u8> {
    encode(sequence, CMD_DEVICE_ID, &[])
}

/// Read request: valid flag 0, no value.
pub fn query(sequence: i32, command: i32, target: i32) -> Vec<u8> {
    encode(sequence, command, &functional_payload(command, target, None, None))
}

pub fn brightness(sequence: i32, target: i32, percent: f64) -> Vec<u8> {
    encode(sequence, CMD_BRIGHTNESS, &functional_payload(CMD_BRIGHTNESS, target, Some(percent), None))
}

pub fn temperature(sequence: i32, target: i32, kelvin: i32) -> Vec<u8> {
    encode(sequence, CMD_TEMPERATURE, &functional_payload(CMD_TEMPERATURE, target, None, Some(kelvin)))
}

fn functional_payload(command: i32, target: i32, percent: Option<f64>, kelvin: Option<i32>) -> Vec<u8> {
    let is_brightness = command == CMD_BRIGHTNESS;
    let mut payload = vec![0u8; if is_brightness { 7 } else { 5 }];
    put_le16(&mut payload, 0, target);
    if percent.is_some() || kelvin.is_some() {
        payload[2] = 1;
        if is_brightness {
            put_float_le(&mut payload, 3, percent.unwrap_or(0.0));
        } else {
            put_le16(&mut payload, 3, kelvin.unwrap_or(MIN_KELVIN));
        }
    }
    payload
}

/// Incremental notification parser: returns (leftover bytes, complete frames this round).
pub fn parse(remainder: &[u8], chunk: &[u8]) -> (Vec<u8>, Vec<Frame>) {
    let mut bytes = remainder.to_vec();
    bytes.extend_from_slice(chunk);
    let mut frames = Vec::new();
    let mut offset = 0;
    while offset < bytes.len() {
        if bytes[offset] != HEADER_0 {
            offset += 1;
            continue;
        }
        if offset + 1 >= bytes.len() {
            break;
        }
        if bytes[offset + 1] != HEADER_1 {
            offset += 1;
            continue;
        }
        if bytes.len() - offset < 4 {
            break;
        }
        let body = le16(&bytes, offset + 2) as usize;
        if !(MIN_BODY..=MAX_BODY).contains(&body) {
            offset += 1;
            continue;
        }
        let body_end = offset + 4 + body;
        if bytes.len() < body_end + 2 {
            break;
        }
        if le16(&bytes, body_end) != crc16(&bytes[offset + 4..body_end]) as i32 {
            offset += 1;
            continue;
        }
        frames.push(Frame {
            frame_type: le16(&bytes, offset + 4),
            sequence: le16(&bytes, offset + 6),
            command: le16(&bytes, offset + 8),
            payload: bytes[offset + 10..body_end].to_vec(),
        });
        offset = body_end + 2;
    }
    let rest = bytes[offset.min(bytes.len())..].to_vec();
    (rest, frames)
}

pub fn read_device_id(frame: &Frame) -> Option<i32> {
    if frame.frame_type != TYPE_REPLY || frame.command != CMD_DEVICE_ID || frame.payload.len() != 2 {
        return None;
    }
    Some(le16(&frame.payload, 0))
}

/// The 0x2003 reply is NUL-separated ASCII containing a `PL103` / `PL105` product code.
pub fn read_device_info(frame: &Frame) -> Option<String> {
    if frame.frame_type != TYPE_REPLY || frame.command != CMD_DEVICE_INFO {
        return None;
    }
    let text: String = frame.payload.iter().map(|&b| b as char).collect();
    text.split('\0').map(|s| s.trim().to_uppercase()).find(|s| PRODUCT_CODES.contains(&s.as_str())).map(|s| s.to_string())
}

pub fn read_brightness(frame: &Frame, target: i32) -> Option<f64> {
    if !matches_read(frame, CMD_BRIGHTNESS, target, 7) {
        return None;
    }
    Some(float_le(&frame.payload, 3)).filter(|v| v.is_finite() && (0.0..=100.0).contains(v))
}

pub fn read_temperature(frame: &Frame, target: i32) -> Option<i32> {
    if !matches_read(frame, CMD_TEMPERATURE, target, 5) {
        return None;
    }
    Some(le16(&frame.payload, 3)).filter(|v| (MIN_KELVIN..=MAX_KELVIN).contains(v))
}

fn matches_read(frame: &Frame, command: i32, target: i32, length: usize) -> bool {
    frame.frame_type == TYPE_REPLY
        && frame.command == command
        && frame.payload.len() == length
        && le16(&frame.payload, 0) == target
        && frame.payload[2] == 0
}

/// Rounds to 100 K (halves to even, as Kotlin `round`) and clamps to 2700..6500.
pub fn normalize_kelvin(kelvin: i32) -> i32 {
    let (q, r) = (kelvin.div_euclid(KELVIN_STEP), kelvin.rem_euclid(KELVIN_STEP));
    let q = q + match r.cmp(&(KELVIN_STEP / 2)) {
        core::cmp::Ordering::Greater => 1,
        core::cmp::Ordering::Equal => q & 1,
        core::cmp::Ordering::Less => 0,
    };
    (q * KELVIN_STEP).clamp(MIN_KELVIN, MAX_KELVIN)
}

pub fn normalize_brightness(percent: i32) -> i32 {
    percent.clamp(0, 100)
}
