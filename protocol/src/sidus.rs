//! Sidus Mesh (amaran) vendor payload for opcode 0x26, always 10 bytes.
//!
//! byte0 = sum(byte1..9) & 0xFF; byte9 bits 0..6 = command type, bit 7 = 1 write / 0 read.
//! Fields are packed LSB-first: bit offset p lives in byte p/8 at bit p%8.

use crate::{round_div, InvalidArgument, Result};

pub const OPCODE: u8 = 0x26;
pub const FIRMWARE_OPCODE: u8 = 0x33;
pub const CMD_GET_VER: i32 = 0;
pub const CMD_HSI: i32 = 1;
pub const CMD_CCT: i32 = 2;
pub const CMD_GEL: i32 = 3;
pub const CMD_RGBW: i32 = 4;
pub const CMD_XY: i32 = 5;
pub const CMD_SYSTEM_EFFECT: i32 = 7;
pub const CMD_FAN_SPEED: i32 = 9;
pub const CMD_GET_POWER: i32 = 10;
pub const CMD_SLEEP: i32 = 12;
pub const CMD_GET_MENU: i32 = 14;
pub const CMD_BRIGHTNESS: i32 = 15;
pub const CMD_FACTORY_RESET: i32 = 27;
pub const CMD_LIGHT_EFFECT_III: i32 = 33;
pub const CMD_SYSTEM_EFFECT_II: i32 = 34;
pub const CMD_STAND_BY: i32 = 55;
pub const CMD_CHECK_FAST_PROVISIONING: i32 = 127;
pub const EFFECT_OFF: i32 = 15;

pub type Payload = [u8; 10];

/// Packs `(value, width)` fields into 80 bits; a value must be non-negative and fit its width.
pub fn pack(fields: impl IntoIterator<Item = (i32, u32)>) -> Result<Payload> {
    let mut out = [0u8; 10];
    let mut pos = 0usize;
    for (value, width) in fields {
        // Widths past 62 bits can only fail the 80-bit total; the guards keep the shifts in range.
        if value < 0 || (width < 63 && value as i64 >= 1i64 << width) {
            return Err(InvalidArgument("value does not fit its bit width"));
        }
        for i in 0..width {
            if i < 32 && (value >> i) & 1 == 1 && pos < 80 {
                out[pos / 8] |= 1 << (pos % 8);
            }
            pos += 1;
        }
    }
    if pos != 80 {
        return Err(InvalidArgument("payload must be 80 bits"));
    }
    out[0] = out[1..].iter().fold(0u8, |a, &b| a.wrapping_add(b));
    Ok(out)
}

fn with_tail(fields: &[(i32, u32)], cmd: i32, opera: i32) -> Result<Payload> {
    pack(fields.iter().copied().chain([(cmd, 7), (opera, 1)]))
}

pub fn on_off(on: bool) -> Result<Payload> {
    with_tail(&[(0, 8), (0, 20), (0, 20), (0, 8), (0, 3), (0, 3), (on as i32, 2), (8, 8)], CMD_LIGHT_EFFECT_III, 1)
}

/// `intensity` 0..1000.
pub fn brightness(intensity: i32, value_mode: i32) -> Result<Payload> {
    with_tail(&[(0, 8), (0, 20), (0, 20), (0, 13), (value_mode, 1), (intensity, 10)], CMD_BRIGHTNESS, 1)
}

/// Kotlin defaults: `gm = 100`, `gm_flag = 0`, `sleep_mode = 1`.
pub fn cct(intensity: i32, kelvin: i32, gm: i32, gm_flag: i32, sleep_mode: i32) -> Result<Payload> {
    let cct_value = kelvin / 10;
    let cct_high = (kelvin > 10000) as i32;
    let (gm_high, gm_value) = if gm_flag == 0 {
        (0, if gm > 100 { gm / 10 } else { round_div(gm as i64, 10) as i32 })
    } else {
        let high = (gm > 100) as i32;
        (high, if high == 1 { gm - 100 } else { gm })
    };
    with_tail(
        &[
            (0, 8), (sleep_mode, 1), (0, 20), (0, 13), (cct_high, 1), (gm_flag, 1),
            (gm_high, 1), (gm_value, 7), (cct_value, 10), (intensity, 10),
        ],
        CMD_CCT,
        1,
    )
}

/// Kotlin defaults: `kelvin = 5600`, `gm = 0`, `gm_flag = 0`, `sleep_mode = 1`.
pub fn hsi(intensity: i32, hue: i32, saturation: i32, kelvin: i32, gm: i32, gm_flag: i32, sleep_mode: i32) -> Result<Payload> {
    let cct_value = kelvin / 50;
    let cct_high = (kelvin > 10000) as i32;
    let (gm_high, gm_value) = if gm_flag == 0 {
        (0, round_div(gm as i64, 10) as i32)
    } else {
        let high = (gm > 100) as i32;
        (high, if high == 1 { gm - 100 } else { gm })
    };
    with_tail(
        &[
            (0, 8), (sleep_mode, 1), (0, 19), (cct_high, 1), (gm_flag, 1), (gm_high, 1),
            (gm_value, 7), (cct_value, 8), (saturation, 7), (hue, 9), (intensity, 10),
        ],
        CMD_HSI,
        1,
    )
}

pub fn fan_speed(mode: i32, fixture_speed: i32) -> Result<Payload> {
    with_tail(&[(0, 8), (0, 20), (0, 20), (fixture_speed, 16), (mode, 8)], CMD_FAN_SPEED, 1)
}

pub fn fan_query() -> Result<Payload> {
    with_tail(&[(0, 8), (0, 20), (0, 20), (0, 16), (0, 8)], CMD_FAN_SPEED, 0)
}

pub fn sleep(mode: i32) -> Result<Payload> {
    with_tail(&[(0, 8), (0, 20), (0, 20), (0, 16), (mode, 8)], CMD_SLEEP, 1)
}

pub fn standby(mode: i32) -> Result<Payload> {
    with_tail(&[(0, 8), (0, 20), (0, 20), (0, 16), (mode, 8)], CMD_STAND_BY, 1)
}

pub fn effect_off() -> Result<Payload> {
    with_tail(&[(0, 8), (0, 1), (0, 20), (0, 20), (0, 15), (EFFECT_OFF, 8)], CMD_SYSTEM_EFFECT, 1)
}

/// Generic read request (VersionProtocol layout).
pub fn query(cmd: i32) -> Result<Payload> {
    pack([(0, 8), (0, 20), (0, 20), (0, 20), (0, 4), (cmd, 7), (0, 1)])
}

pub fn get_power() -> Result<Payload> {
    pack([(0, 8), (1, 24), (0, 24), (0, 16), (CMD_GET_POWER, 7), (0, 1)])
}

/// Command type of a received payload, −1 if too short.
pub fn command_type(params: &[u8]) -> i32 {
    if params.len() < 10 {
        return -1;
    }
    (params[9] & 0x7F) as i32
}

/// 1 write / 0 read, −1 if too short.
pub fn opera_type(params: &[u8]) -> i32 {
    if params.len() < 10 {
        return -1;
    }
    (params[9] >> 7) as i32
}
