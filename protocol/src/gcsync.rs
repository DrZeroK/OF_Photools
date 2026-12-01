//! GCSync (INKEE GC series) broadcast payload, sent as manufacturer data (company 0x004E).
//!
//! 16 bytes: `7F 6D 3F 65 | seq | 06 | addr[3] | group | cmd | params[5]`,
//! with `params = 00 | mode | v1 | v2 | v3`. Verified against GC30 + official app btsnoop logs.

use crate::{round_div, InvalidArgument, Result};
use alloc::string::String;
use alloc::vec::Vec;

pub const MANUFACTURER_ID: u16 = 0x004E;
pub const PREFIX: [u8; 4] = [0x7F, 0x6D, 0x3F, 0x65];
pub const VERSION: u8 = 0x06;
pub const FRAME_SIZE: usize = 16;
/// Target address of bind frames: every light.
pub const BROADCAST_ADDRESS: Address = [0xFF; 3];
pub const GROUP_ANY: i32 = 0xFE;
pub const GROUP_MASTER: i32 = 0x01;
pub const GROUP_DEFAULT: i32 = 0x02;

pub const MODE_WHITE: i32 = 0x01;
pub const MODE_FX: i32 = 0x03;
/// Mode of the HSI-type colour effects (21/22); 23/24 still use [`MODE_FX`].
pub const MODE_FX_HSI: i32 = 0x04;

pub const CMD_BIND: i32 = 0x10;
pub const CMD_UNBIND: i32 = 0x11;
/// On = 0x41, off = 0x42 (corrected by a controlled air capture on 2026-12-01).
pub const CMD_ON: i32 = 0x41;
pub const CMD_OFF: i32 = 0x42;
pub const CMD_BRIGHTNESS: i32 = 0x43;
pub const CMD_CCT: i32 = 0x46;
pub const CMD_HSI: i32 = 0x4A;
pub const CMD_FX: i32 = 0xA0;
pub const CMD_FX_COLOR: i32 = 0xB0;
pub const CMD_TURBO: i32 = 0xA1;
pub const CMD_FAN: i32 = 0xA2;
pub const FAN_AUTO: i32 = 0x05;
pub const FAN_MANUAL: i32 = 0x06;

pub const MIN_KELVIN: i32 = 2700;
pub const MAX_KELVIN: i32 = 6500;
pub const KELVIN_STEP: i32 = 38;

pub type Frame = [u8; FRAME_SIZE];
pub type Address = [u8; 3];

pub fn build(seq: i32, address: &Address, group: i32, cmd: i32, params: &[u8; 5]) -> Frame {
    let mut out = [0u8; FRAME_SIZE];
    out[..4].copy_from_slice(&PREFIX);
    out[4] = seq as u8;
    out[5] = VERSION;
    out[6..9].copy_from_slice(address);
    out[9] = group as u8;
    out[10] = cmd as u8;
    out[11..].copy_from_slice(params);
    out
}

fn params(mode: i32, v1: i32, v2: i32, v3: i32) -> [u8; 5] {
    [0, mode as u8, v1 as u8, v2 as u8, v3 as u8]
}

/// Writes `address` + `group` to a light inside its pairing window (10 s after power-on).
pub fn bind(seq: i32, address: &Address, group: i32) -> Frame {
    build(seq, &BROADCAST_ADDRESS, GROUP_ANY, CMD_BIND, &[address[0], address[1], address[2], group as u8, 0])
}

pub fn unbind(seq: i32, address: &Address, group: i32) -> Frame {
    build(seq, &BROADCAST_ADDRESS, GROUP_ANY, CMD_UNBIND, &[address[0], address[1], address[2], group as u8, 0])
}

pub fn on(seq: i32, address: &Address, group: i32) -> Frame {
    build(seq, address, group, CMD_ON, &params(MODE_WHITE, 1, 0, 0))
}

pub fn off(seq: i32, address: &Address, group: i32) -> Frame {
    build(seq, address, group, CMD_OFF, &params(MODE_WHITE, 1, 0, 0))
}

/// `value` brightness percent 0..100.
pub fn brightness(seq: i32, address: &Address, group: i32, value: i32) -> Frame {
    build(seq, address, group, CMD_BRIGHTNESS, &params(MODE_WHITE, 0, value.clamp(0, 100), 0))
}

/// Kelvin → 0..100 step (2700 K → 0, 6500 K → 100); effect frames share this mapping.
pub fn cct_step(kelvin: i32) -> i32 {
    round_div(kelvin as i64 - MIN_KELVIN as i64, KELVIN_STEP as i64).clamp(0, 100) as i32
}

pub fn cct(seq: i32, address: &Address, group: i32, kelvin: i32) -> Frame {
    build(seq, address, group, CMD_CCT, &params(MODE_WHITE, cct_step(kelvin), 0, 0))
}

/// `hue` 0..360 (its high byte goes in params[0]), `sat` / `intensity` 0..100.
pub fn hsi(seq: i32, address: &Address, group: i32, hue: i32, sat: i32, intensity: i32) -> Frame {
    let h = hue.clamp(0, 360);
    let mut p = params(MODE_WHITE, h, sat.clamp(0, 100), intensity.clamp(0, 100));
    p[0] = (h >> 8) as u8;
    build(seq, address, group, CMD_HSI, &p)
}

/// White-group effect, official icons 1..12.
pub fn fx(seq: i32, address: &Address, group: i32, index: i32, brightness: i32, speed: i32) -> Result<Frame> {
    if !(1..=12).contains(&index) {
        return Err(InvalidArgument("white effects are 1..12; use fx_color for 21..24"));
    }
    Ok(build(seq, address, group, CMD_FX, &params(MODE_FX, index, brightness.clamp(0, 100), speed.clamp(0, 100))))
}

/// Colour-group effect, official icons 21..24 (colour lights only); a separate B0 frame, not A0.
pub fn fx_color(seq: i32, address: &Address, group: i32, index: i32, brightness: i32, speed: i32) -> Result<Frame> {
    if !(21..=24).contains(&index) {
        return Err(InvalidArgument("colour effects are 21..24"));
    }
    let mode = if index <= 22 { MODE_FX_HSI } else { MODE_FX };
    Ok(build(seq, address, group, CMD_FX_COLOR, &params(mode, index, brightness.clamp(0, 100), speed.clamp(0, 100))))
}

pub fn turbo(seq: i32, address: &Address, group: i32) -> Frame {
    build(seq, address, group, CMD_TURBO, &params(MODE_WHITE, 1, 0, 0))
}

/// `level` [`FAN_AUTO`] or [`FAN_MANUAL`].
pub fn fan(seq: i32, address: &Address, group: i32, level: i32) -> Frame {
    build(seq, address, group, CMD_FAN, &params(MODE_WHITE, level, 0, 0))
}

/// Parses `1A2B3C` / `1A:2B:3C` / `1A-2B-3C` into a 3-byte address.
pub fn address_from_hex(text: &str) -> Result<Address> {
    let cleaned: String = text.chars().filter(|&c| c != ':' && c != '-').collect();
    let chars: Vec<char> = cleaned.trim().chars().collect();
    if chars.len() != 6 {
        return Err(InvalidArgument("address must be 6 hex digits"));
    }
    let mut out = [0u8; 3];
    for (i, o) in out.iter_mut().enumerate() {
        let pair: String = chars[i * 2..i * 2 + 2].iter().collect();
        *o = i32::from_str_radix(&pair, 16).map_err(|_| InvalidArgument("address must be hex"))? as u8;
    }
    Ok(out)
}

pub fn address_to_hex(address: &Address) -> String {
    crate::hex(address).to_uppercase()
}
