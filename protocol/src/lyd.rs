//! LTF "MODE2 remote broadcast" frame (iBeacon-shaped manufacturer data, company 0xFFFF).
//!
//! 23 bytes: `02 15 FA A5 00 00 11 11 AB CD 01 23 BE 89 | CH(u32 BE) | major(u16 BE) | minor(u16 BE) | P`
//! - major low 3 bits = group (A=0..F=5); HSI adds `0x8000 + (S << 8)`, FX adds `effectId * 8`;
//! - minor: CCT `(K/100)*512`, HSI hue 0..360, FX 0;
//! - P: brightness 0..100, 0 when off.
//!
//! A full-state frame, not a command: the light keeps whatever it last kept hearing.

use crate::effect::EffectType;
use crate::{ltf, round_div, InvalidArgument, Result};

pub const MANUFACTURER_ID: u16 = 0xFFFF;
pub const FRAME_SIZE: usize = 23;
pub const GROUPS: &str = "ABCDEF";
pub const MIN_KELVIN: i32 = 2500;
pub const MAX_KELVIN: i32 = 9900;

const HEADER: [u8; 14] = [0x02, 0x15, 0xFA, 0xA5, 0x00, 0x00, 0x11, 0x11, 0xAB, 0xCD, 0x01, 0x23, 0xBE, 0x89];

/// Channel 1..100 and group A..F, as shown on the light.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct LydAddress {
    pub channel: i32,
    pub group: char,
}

impl LydAddress {
    pub fn new(channel: i32, group: char) -> Result<Self> {
        if !(1..=100).contains(&channel) {
            return Err(InvalidArgument("CH must be 1..100"));
        }
        if !('A'..='F').contains(&group) {
            return Err(InvalidArgument("group must be A..F"));
        }
        Ok(Self { channel, group })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Cct,
    Hsi,
    Fx,
}

/// The light's complete target state; one broadcast carries all of it.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct State {
    pub power: bool,
    /// 0..100
    pub brightness: i32,
    pub mode: Mode,
    pub kelvin: i32,
    /// 0..360
    pub hue: i32,
    /// 0..100
    pub saturation: i32,
    pub effect: EffectType,
}

impl Default for State {
    fn default() -> Self {
        Self {
            power: true,
            brightness: 100,
            mode: Mode::Cct,
            kelvin: 5600,
            hue: 0,
            saturation: 100,
            effect: EffectType::Flash,
        }
    }
}

/// Rounds to 100 K and clamps to 2500..9900.
pub fn temperature(kelvin: i32) -> i32 {
    (round_div(kelvin as i64, 100) * 100).clamp(MIN_KELVIN as i64, MAX_KELVIN as i64) as i32
}

/// LYD effect ids match LTF modsub values one to one.
pub fn effect_id(effect: EffectType) -> i32 {
    ltf::effect_modsub(effect)
}

pub fn encode(address: &LydAddress, state: &State) -> Result<[u8; FRAME_SIZE]> {
    let group = GROUPS.find(address.group).ok_or(InvalidArgument("group must be A..F"))? as i32;
    let mut frame = [0u8; FRAME_SIZE];
    frame[..14].copy_from_slice(&HEADER);
    frame[14..18].copy_from_slice(&(address.channel as u32).to_be_bytes());
    let mut major = group;
    let mut minor = 0;
    match state.mode {
        Mode::Cct => minor = temperature(state.kelvin) / 100 * 512,
        Mode::Hsi => {
            major += 0x8000 + (state.saturation.clamp(0, 100) << 8);
            minor = state.hue.clamp(0, 360);
        }
        Mode::Fx => major += effect_id(state.effect) * 8,
    }
    frame[18..20].copy_from_slice(&(major as u16).to_be_bytes());
    frame[20..22].copy_from_slice(&(minor as u16).to_be_bytes());
    frame[22] = if state.power { state.brightness.clamp(0, 100) as u8 } else { 0 };
    Ok(frame)
}
