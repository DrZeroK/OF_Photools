//! LEDLYD / BSC Link GATT frame: `CC cmd + 8 param bytes (zero padded) + FF`, no CRC.
//! GATT service FFF0, write FFF2, notify FFF1; lamps are found by name, not service UUID.

use crate::{InvalidArgument, Result};

pub const SERVICE_UUID16: u16 = 0xFFF0;
pub const NOTIFY_UUID16: u16 = 0xFFF1;
pub const WRITE_UUID16: u16 = 0xFFF2;
pub const NAME_TOKENS: [&str; 2] = ["BF", "BSC"];

pub const HEADER: u8 = 0xCC;
pub const TAIL: u8 = 0xFF;
pub const CMD_POWER: i32 = 0xF1;
pub const CMD_FAN: i32 = 0xF2;
pub const CMD_BRIGHTNESS: i32 = 0xF3;
pub const CMD_CCT: i32 = 0xF4;
pub const CMD_GM: i32 = 0xF5;
pub const CMD_RGB: i32 = 0xF6;
pub const CMD_FX1: i32 = 0xF7;
pub const CMD_FX2: i32 = 0xF8;
pub const CMD_SPEED: i32 = 0xF9;
pub const CMD_HSL: i32 = 0xFA;
pub const CMD_YW: i32 = 0xFB;
pub const CMD_RHYTHM: i32 = 0xFC;
pub const CMD_QUERY: i32 = 0xFD;
pub const CMD_PAGE: i32 = 0xFE;

pub type Frame = [u8; 11];

pub fn build(cmd: i32, params: &[i32]) -> Result<Frame> {
    if params.len() > 8 {
        return Err(InvalidArgument("at most 8 parameter bytes"));
    }
    Ok(frame(cmd, params))
}

fn frame(cmd: i32, params: &[i32]) -> Frame {
    let mut out = [0u8; 11];
    out[0] = HEADER;
    out[1] = cmd as u8;
    for (o, &p) in out[2..10].iter_mut().zip(params) {
        *o = p as u8;
    }
    out[10] = TAIL;
    out
}

pub fn power(on: bool) -> Frame {
    frame(CMD_POWER, &[on as i32])
}

/// `value` 0..100.
pub fn brightness(value: i32) -> Frame {
    frame(CMD_BRIGHTNESS, &[value])
}

/// `progress` 0..100, mapped to the lamp's 0..1 range.
pub fn cct(progress: i32) -> Frame {
    frame(CMD_CCT, &[progress])
}

/// `value` 0..100, sent as `value + 50`.
pub fn green_magenta(value: i32) -> Frame {
    frame(CMD_GM, &[value + 50])
}

pub fn query() -> Frame {
    frame(CMD_QUERY, &[])
}
