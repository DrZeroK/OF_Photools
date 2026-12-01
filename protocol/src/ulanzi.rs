//! Ulanzi lights (Creator 3.0.4). GATT service FFF0, write FFF2, notify FFF1, 20-byte packets.
//! Frame `FF opcode len payload... sum AA`, `sum` = payload bytes summed & 0xFF.

use alloc::vec::Vec;

pub const NAME_TOKEN: &str = "ulanzi";
pub const SETTINGS: i32 = 0xA1;
pub const BRIGHTNESS: i32 = 0xA2;
pub const CCT: i32 = 0xA3;
pub const HSI: i32 = 0xA4;
pub const TINT: i32 = 0xA5;
pub const MODE_CCT: i32 = 0x02;
pub const MODE_HSI: i32 = 0x03;
pub const POWER_ON: i32 = 0x00;
pub const POWER_OFF: i32 = 0x01;

pub fn frame(opcode: i32, payload: &[i32]) -> Vec<u8> {
    let body: Vec<u8> = payload.iter().map(|&p| p as u8).collect();
    let sum = body.iter().map(|&b| b as u32).sum::<u32>() as u8;
    let mut out = Vec::with_capacity(body.len() + 5);
    out.extend_from_slice(&[0xFF, opcode as u8, body.len() as u8]);
    out.extend_from_slice(&body);
    out.extend_from_slice(&[sum, 0xAA]);
    out
}

/// Asked once after connecting: `FF A1 01 30 30 AA`.
pub fn query() -> Vec<u8> {
    frame(SETTINGS, &[0x30])
}

pub fn power(on: bool) -> Vec<u8> {
    frame(SETTINGS, &[if on { POWER_ON } else { POWER_OFF }])
}

pub fn mode(mode: i32) -> Vec<u8> {
    frame(SETTINGS, &[mode])
}

/// `percent` 0..100.
pub fn brightness(percent: i32) -> Vec<u8> {
    frame(BRIGHTNESS, &[percent.clamp(0, 100)])
}

pub fn cct(kelvin: i32) -> Vec<u8> {
    let k = kelvin.clamp(1000, 20000);
    frame(CCT, &[k >> 8, k & 0xFF])
}

pub fn hsi(hue: i32, saturation: i32) -> Vec<u8> {
    let h = ((hue % 360) + 360) % 360;
    frame(HSI, &[h >> 8, h & 0xFF, saturation.clamp(0, 100)])
}

/// `tint` −10..10.
pub fn tint(tint: i32) -> Vec<u8> {
    frame(TINT, &[(tint.clamp(-10, 10) + 10) & 0xFF])
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Status {
    pub power: bool,
    pub brightness: Option<i32>,
    pub kelvin: Option<i32>,
    pub hue: Option<i32>,
    pub saturation: Option<i32>,
    pub effect_code: i32,
    pub supports_tint: bool,
    pub tint: Option<i32>,
    pub min_kelvin: Option<i32>,
    pub max_kelvin: Option<i32>,
    pub brightness_max: Option<i32>,
}

impl Status {
    /// Effect codes 2 / 3 mean CCT / HSI mode; 4..46 are effects (reported as 4).
    pub fn mode(&self) -> Option<i32> {
        mode_of(self.effect_code)
    }
}

/// Effect codes 2 / 3 mean CCT / HSI mode; 4..46 are effects (reported as 4).
pub fn mode_of(effect_code: i32) -> Option<i32> {
    match effect_code {
        MODE_CCT => Some(MODE_CCT),
        MODE_HSI => Some(MODE_HSI),
        4..=46 => Some(0x04),
        _ => None,
    }
}

/// Status reply (`FF B1 <total length 19> ...`); `None` when it does not parse.
pub fn parse_status(data: &[u8]) -> Option<Status> {
    if data.len() < 19 || data[0] != 0xFF || data[1] != 0xB1 || data[2] as usize != data.len() {
        return None;
    }
    let power = data[11];
    if power != 0 && power != 1 {
        return None;
    }
    let u = |i: usize| data[i] as i32;
    let word = |i: usize| (u(i) << 8) | u(i + 1);
    let (kelvin, hue, sat) = (word(4), word(6), u(8));
    let (low, high) = (word(12), word(14));
    let range_ok = |v: i32| (1000..=20000).contains(&v) && low <= high;
    Some(Status {
        power: power == 1,
        brightness: Some(u(3)).filter(|&v| v <= 100),
        kelvin: Some(kelvin).filter(|v| (1000..=20000).contains(v)),
        hue: Some(hue).filter(|&v| v <= 360).map(|v| v % 360),
        saturation: Some(sat).filter(|&v| v <= 100),
        effect_code: u(10),
        supports_tint: u(16) == 1,
        tint: if u(16) == 1 && u(9) <= 20 { Some(u(9) - 10) } else { None },
        min_kelvin: Some(low).filter(|&v| range_ok(v)),
        max_kelvin: Some(high).filter(|&v| range_ok(v)),
        brightness_max: Some(u(18)).filter(|v| (1..=100).contains(v)),
    })
}
