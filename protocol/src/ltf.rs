//! LTF (轻装时代) direct-GATT protocol. GATT FFF0, write FFF3 (no response), notify FFF4.
//!
//! The lamp broadcasts a 10-byte state frame; the same frame is written to change mode / kelvin / hue.
//! CCT-page brightness uses the 6-byte LIGHT frame instead.

use crate::effect::EffectType;
use crate::{InvalidArgument, Result};
use alloc::vec::Vec;

pub const SERVICE_UUID16: u16 = 0xFFF0;
pub const WRITE_UUID16: u16 = 0xFFF3;
pub const NOTIFY_UUID16: u16 = 0xFFF4;
pub const NAME_PREFIXES: [&str; 2] = ["LTF_MWRGB", "LYD_MWRGB"];

pub const HEADER: i32 = 0xAA;
pub const CMD_LIGHT: i32 = 1;
pub const CMD_SPEED: i32 = 2;
pub const CMD_FIXED_MODE: i32 = 3;
pub const CMD_PALETTE: i32 = 4;
pub const CMD_MIC: i32 = 7;
pub const CMD_DEVICE_SWITCH: i32 = 8;
pub const CMD_RGB_SWITCH: i32 = 9;
pub const CMD_SET_PWM: i32 = 10;
pub const CMD_OPEN: i32 = 11;
pub const CMD_CLOSE: i32 = 12;

/// Mode byte of the state frame.
pub const MODE_OFF: i32 = 0;
pub const MODE_CCT: i32 = 1;
pub const MODE_HSI: i32 = 2;
pub const MODE_EFFECTS: i32 = 3;

/// Effect → modsub from the app's effect picker (Flash=1, Flash2=2, TV=3, Strobe1..3=12..14).
pub fn effect_modsub(effect: EffectType) -> i32 {
    match effect {
        EffectType::Flash => 1,
        EffectType::FlashFast => 2,
        EffectType::TvScreen => 3,
        EffectType::Strobe1 => 12,
        EffectType::Strobe2 => 13,
        EffectType::Strobe3 => 14,
        // GCSync effects never reach an LTF light.
        _ => 1,
    }
}

pub fn effect_from_modsub(modsub: i32) -> Option<EffectType> {
    EffectType::LEGACY.into_iter().find(|&e| effect_modsub(e) == modsub)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Snapshot {
    pub mode: i32,
    pub modsub: i32,
    pub brightness: i32,
    pub kelvin: i32,
    pub hue: i32,
    pub saturation: i32,
    pub flashmod: i32,
    pub tnum: i32,
    pub freq: i32,
}

/// `(0xAA + cmd + len + data…) & 0xFF`.
pub fn check(cmd: i32, data: &[i32]) -> i32 {
    (HEADER + cmd + data.len() as i32 + data.iter().sum::<i32>()) & 0xFF
}

fn command(cmd: i32, data: &[i32]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len() + 4);
    out.extend_from_slice(&[HEADER as u8, cmd as u8, data.len() as u8]);
    out.extend(data.iter().map(|&d| d as u8));
    out.push(check(cmd, data) as u8);
    out
}

/// `area` 0 = all, 1/2 = zones; `brightness` 0..100.
pub fn light(area: i32, brightness: i32) -> Result<Vec<u8>> {
    if !(0..=2).contains(&area) {
        return Err(InvalidArgument("area must be 0..2"));
    }
    if !(0..=100).contains(&brightness) {
        return Err(InvalidArgument("brightness must be 0..100"));
    }
    Ok(command(CMD_LIGHT, &[area, brightness]))
}

/// RGB channel switch; the HSI page uses it instead of the state frame.
pub fn rgb_switch(area: i32, on: i32) -> Vec<u8> {
    command(CMD_RGB_SWITCH, &[area, on])
}

pub fn device_switch(area: i32, on: i32) -> Vec<u8> {
    command(CMD_DEVICE_SWITCH, &[area, on])
}

pub fn palette(area: i32, r: i32, g: i32, b: i32) -> Vec<u8> {
    command(CMD_PALETTE, &[area, r, g, b])
}

pub fn speed(area: i32, value: i32) -> Vec<u8> {
    command(CMD_SPEED, &[area, value])
}

pub fn mic(area: i32, value: i32) -> Vec<u8> {
    command(CMD_MIC, &[area, value])
}

pub fn open() -> Vec<u8> {
    command(CMD_OPEN, &[0])
}

pub fn close() -> Vec<u8> {
    command(CMD_CLOSE, &[0])
}

/// `kelvin100` is kelvin / 100 (25..99).
#[allow(clippy::too_many_arguments)]
pub fn state_frame(
    mode: i32,
    modsub: i32,
    brightness: i32,
    kelvin100: i32,
    hue: i32,
    saturation: i32,
    flashmod: i32,
    tnum: i32,
    freq: i32,
) -> [u8; 10] {
    [
        mode as u8,
        modsub as u8,
        brightness as u8,
        kelvin100 as u8,
        (hue & 0xFF) as u8,
        ((hue >> 8) & 0xFF) as u8,
        saturation as u8,
        flashmod as u8,
        tnum as u8,
        freq as u8,
    ]
}

/// The snapshot's state frame with its mode replaced by `mode` (pass `s.mode` to keep it).
pub fn state_frame_snapshot(s: &Snapshot, mode: i32) -> [u8; 10] {
    state_frame(mode, s.modsub, s.brightness, s.kelvin / 100, s.hue, s.saturation, s.flashmod, s.tnum, s.freq)
}

/// Brightness frame. A 150 W lamp on a 60 W supply reboots on "on + P=0", so zero brightness
/// sends the off frame (mode 0) and the P byte never drops below 1.
///
/// `value` user brightness 0..1000; `active_mode` the last mode the light was on in.
pub fn brightness_frame(s: &Snapshot, value: i32, active_mode: i32) -> Result<[u8; 10]> {
    if !(0..=1000).contains(&value) {
        return Err(InvalidArgument("brightness must be 0..1000"));
    }
    if value <= 0 {
        return Ok(state_frame_snapshot(&Snapshot { brightness: s.brightness.max(1), ..*s }, MODE_OFF));
    }
    let percent = ((value + 5) / 10).clamp(1, 100);
    let mode = if active_mode > 0 { active_mode } else { MODE_CCT };
    Ok(state_frame_snapshot(&Snapshot { brightness: percent, ..*s }, mode))
}

pub fn parse(bytes: &[u8]) -> Option<Snapshot> {
    if bytes.len() < 10 {
        return None;
    }
    let u = |i: usize| bytes[i] as i32;
    Some(Snapshot {
        mode: u(0),
        modsub: u(1),
        brightness: u(2),
        kelvin: u(3) * 100,
        hue: u(4) | (u(5) << 8),
        saturation: u(6),
        flashmod: u(7),
        tnum: u(8),
        freq: u(9),
    })
}
