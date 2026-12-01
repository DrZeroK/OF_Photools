//! Yongnuo continuous lights (YONGNUO app), GATT frames `AE ... 56`; the address is the CH on the light.
//! Status reply `AE 23 <len> pcHi pcLo .. CH ..` (byte 6 channel, bytes 3..4 product code).

pub const NAME_TOKEN: &str = "yongnuo";

/// Models with a 0.1 % brightness digit (YNPAD100RGB / YNLUX100RGB / YNLUX300RGB / YN150ULTRARGB / YN150ULTRABI).
pub const DECIMAL_PRODUCTS: [i32; 5] = [287, 1044, 1051, 1053, 1052];

pub fn query() -> [u8; 4] {
    [0xAE, 0x22, 0x04, 0x56]
}

pub fn power(channel: i32, on: bool) -> [u8; 6] {
    [0xAE, 0x01, 0x06, channel as u8, on as u8, 0x56]
}

pub fn cct(channel: i32, kelvin: i32, percent: i32, tenths: i32, decimal: bool) -> [u8; 10] {
    let k = kelvin.clamp(1000, 20000);
    let (hi, lo) = ((k >> 8) as u8, (k & 0xFF) as u8);
    if decimal {
        [0xAE, 0x03, 0x09, channel as u8, hi, lo, percent as u8, 0xA0, tenths as u8, 0x56]
    } else {
        [0xAE, 0x03, 0x0A, channel as u8, hi, lo, percent as u8, 0x00, 0x64, 0x56]
    }
}

pub fn hsi(channel: i32, hue: i32, saturation: i32, percent: i32) -> [u8; 8] {
    [0xAE, 0x07, 0x09, channel as u8, (hue >> 8) as u8, (hue & 0xFF) as u8, saturation as u8, percent as u8]
}

/// `correction` is the frame's tint value (−10..10 offset, then & 0xFF).
pub fn tint(channel: i32, correction: i32) -> [u8; 6] {
    [0xAE, 0x0F, 0x07, channel as u8, correction as u8, 0x56]
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Status {
    pub channel: i32,
    pub product_code: i32,
}

/// Parses an `AE 23` status reply for its channel and product code.
pub fn parse_status(data: &[u8]) -> Option<Status> {
    if data.len() < 7 || data[0] != 0xAE || data[1] != 0x23 {
        return None;
    }
    let channel = data[6] as i32;
    if channel == 0 {
        return None;
    }
    Some(Status { channel, product_code: ((data[3] as i32) << 8) | data[4] as i32 })
}
