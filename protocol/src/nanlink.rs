//! NANLINK lights in LightHub's own SIG Mesh network: raw Feasy frames over vendor opcode 0xC1.
//! Ported from `NanlinkFrame` / `NanlinkCmd` / `NanlinkEffect` / `WandEffectSettings`.

use crate::{InvalidArgument, Result};
use alloc::string::String;
use alloc::vec;
use alloc::vec::Vec;

// FeasyMesh vendor model: VendorModelMessageUnacked(appKey, 0x11111111, 0x1111, opcode 0xC1, params).
pub const VENDOR_OPCODE: u8 = 0xC1;
pub const VENDOR_COMPANY: u32 = 0x11111111;
pub const VENDOR_MODEL: u16 = 0x1111;

/// UsrCommand serial wrapper:
/// `FA 55 | len(BE16) = payload + 9 | 01 | payload | sum16BE(1 + Σ previous bytes) | 0D 0A`.
pub fn usr_command(payload: &[u8]) -> Vec<u8> {
    let len = payload.len() + 9;
    let mut out = Vec::with_capacity(len);
    out.extend_from_slice(&[0xFA, 0x55, (len >> 8) as u8, len as u8, 0x01]);
    out.extend_from_slice(payload);
    let sum = 1 + out.iter().map(|&b| b as u32).sum::<u32>();
    out.extend_from_slice(&[(sum >> 8) as u8, sum as u8, 0x0D, 0x0A]);
    out
}

/// Fields FeasyDeviceInfo reads from the mesh device UUID.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NanlinkProtocol {
    pub channel: i32,
    pub light_type: i32,
    pub device_id: String,
    pub version: i32,
}

impl NanlinkProtocol {
    pub fn from_uuid(uuid: &str) -> Result<Self> {
        let hex: Vec<char> = uuid.chars().filter(|&c| c != '-').collect();
        if hex.len() != 32 {
            return Err(InvalidArgument("invalid NANLINK device UUID"));
        }
        let sub = |a: usize, b: usize| hex[a..b].iter().collect::<String>();
        let num = |a, b| i32::from_str_radix(&sub(a, b), 16).map_err(|_| InvalidArgument("invalid NANLINK device UUID"));
        Ok(Self {
            channel: num(12, 16)?,
            light_type: num(26, 28)? & 1,
            device_id: sub(20, 26),
            version: num(16, 20)? & 0x03FF,
        })
    }

    pub fn wand_cct_mode(&self) -> bool {
        self.device_id.eq_ignore_ascii_case("002006") && self.version > 0
    }
}

pub const CCT: i32 = 0x0202;
pub const HSI: i32 = 0x0301;

fn high(value: i32) -> u8 {
    (value >> 8) as u8
}

fn fast(roll: i32, option: i32, value: i32, p: &NanlinkProtocol, mode: i32) -> Vec<u8> {
    let function = 0x20 | (p.light_type << 3) | if p.wand_cct_mode() { 0x40 } else { 0 };
    // NanMessage.send replaces the channel with FLM/SLM when withModeCode is set.
    let address = if p.wand_cct_mode() { mode } else { p.channel };
    vec![(roll & 7) as u8, function as u8, 0x01, option as u8, high(value), value as u8, high(address), address as u8]
}

/// `mode` is [`CCT`] unless the HSI page is active.
pub fn brightness(roll: i32, percent: i32, p: &NanlinkProtocol, mode: i32) -> Vec<u8> {
    fast(roll, 0x01, percent.clamp(0, 100), p, mode)
}

pub fn cct(roll: i32, kelvin: i32, p: &NanlinkProtocol) -> Vec<u8> {
    fast(roll, 0x03, kelvin, p, CCT)
}

pub fn tint(roll: i32, value: i32, p: &NanlinkProtocol) -> Vec<u8> {
    fast(roll, 0x04, value, p, CCT)
}

fn normal(roll: i32, p: &NanlinkProtocol, model: i32, values: &[u8]) -> Vec<u8> {
    let mut out = vec![
        (roll & 7) as u8,
        (0x24 | (p.light_type << 3)) as u8,
        high(p.channel),
        p.channel as u8,
        1,
        1,
        model as u8,
    ];
    out.extend_from_slice(values);
    out
}

/// One full standard-CCT command for device 002006 (assets/002006.json).
pub fn cct_standard(roll: i32, percent: i32, kelvin: i32, p: &NanlinkProtocol, tint: i32) -> Vec<u8> {
    normal(
        roll,
        p,
        1,
        &[0x0B, 0, percent as u8, high(CCT), CCT as u8, 1, high(kelvin), kelvin as u8, high(tint), tint as u8, 1],
    )
}

pub fn hsi(roll: i32, percent: i32, hue: i32, saturation: i32, p: &NanlinkProtocol) -> Vec<u8> {
    normal(roll, p, 1, &[8, 0, percent as u8, high(HSI), HSI as u8, high(hue), hue as u8, saturation as u8])
}

pub fn effect(roll: i32, percent: i32, effect: NanlinkEffect, settings: &WandEffectSettings, p: &NanlinkProtocol) -> Vec<u8> {
    normal(roll, p, 1, &effect.values(percent, settings))
}

pub fn fade(roll: i32, percent: i32, seconds: i32, p: &NanlinkProtocol) -> Vec<u8> {
    normal(roll, p, 4, &[1, 2, 0, percent as u8, high(seconds), seconds as u8])
}

/// Standard wand presets (assets/002006.json), in the app's display order.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NanlinkEffect {
    HueLoop,
    Flash,
    Pulse,
    Storm,
    Police,
    Tv,
    Paparazzi,
    Fire,
    Party,
    BadBulb,
    Firework,
    Explosion,
}

impl NanlinkEffect {
    pub const ALL: [NanlinkEffect; 12] = [
        Self::HueLoop, Self::Flash, Self::Pulse, Self::Storm, Self::Police, Self::Tv,
        Self::Paparazzi, Self::Fire, Self::Party, Self::BadBulb, Self::Firework, Self::Explosion,
    ];

    /// The Kotlin enum name, e.g. `HUE_LOOP`.
    pub fn name(self) -> &'static str {
        match self {
            Self::HueLoop => "HUE_LOOP",
            Self::Flash => "FLASH",
            Self::Pulse => "PULSE",
            Self::Storm => "STORM",
            Self::Police => "POLICE",
            Self::Tv => "TV",
            Self::Paparazzi => "PAPARAZZI",
            Self::Fire => "FIRE",
            Self::Party => "PARTY",
            Self::BadBulb => "BAD_BULB",
            Self::Firework => "FIREWORK",
            Self::Explosion => "EXPLOSION",
        }
    }

    pub fn from_name(name: &str) -> Option<Self> {
        Self::ALL.into_iter().find(|e| e.name() == name)
    }

    pub fn code(self) -> i32 {
        match self {
            Self::HueLoop => 0x04,
            Self::Flash => 0x07,
            Self::Pulse => 0x08,
            Self::Storm => 0x09,
            Self::Police => 0x0A,
            Self::Tv => 0x0B,
            Self::Paparazzi => 0x0C,
            Self::Fire => 0x0D,
            Self::Party => 0x0E,
            Self::BadBulb => 0x0F,
            Self::Firework => 0x10,
            Self::Explosion => 0x11,
        }
    }

    pub fn mode(self) -> i32 {
        0x0700 | self.code()
    }

    pub fn values(self, percent: i32, settings: &WandEffectSettings) -> Vec<u8> {
        let suffix = settings.encode();
        let mut out = vec![(suffix.len() + 5) as u8, 0, percent as u8, 7, self.mode() as u8];
        out.extend_from_slice(&suffix);
        out
    }
}

/// Editable parameters of each wand effect; [`WandEffectSettings::defaults`] encodes to the official frame.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum WandEffectSettings {
    HueLoop { hues: [i32; 2], saturation: i32, seconds: i32, direction: i32, add_on: i32 },
    Flash { color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, interval_ms: i32, ratio: i32, pause: i32 },
    Pulse { color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, rate: i32 },
    /// `interval` / `flashes` are inclusive (first, last) ranges.
    Storm { trigger: i32, kelvin: i32, interval: (i32, i32), flashes: (i32, i32), pause: i32 },
    Police { color: i32, flashes: i32, speed: i32 },
    Tv {
        color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32,
        kelvin_offset: i32, hue_offset: i32, speed: i32, brightness: (i32, i32),
    },
    Paparazzi { kelvin: i32, green_magenta: i32, speed: i32 },
    Fire {
        color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32,
        kelvin_offset: i32, hue_offset: i32, speed: i32, brightness: (i32, i32), flicker: i32,
    },
    /// `saturation` is kept for the editor but is not part of the frame.
    Party { source: i32, count: i32, speed: i32, saturation: i32, hues: Vec<i32>, saturations: Vec<i32> },
    BadBulb { color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, intensity: i32, speed: i32 },
    Firework {
        source: i32, count: i32, speed: i32, afterglow: i32, kelvin: i32, green_magenta: i32,
        kelvin_offset: i32, saturation: i32, hues: Vec<i32>, saturations: Vec<i32>,
    },
    Explosion { trigger: i32, color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, speed: i32, afterglow: i32 },
}

struct Bytes(Vec<u8>);

impl Bytes {
    fn b(mut self, v: i32) -> Self {
        self.0.push(v as u8);
        self
    }
    fn u16(mut self, v: i32) -> Self {
        self.0.extend_from_slice(&[(v >> 8) as u8, v as u8]);
        self
    }
    fn u16s(self, values: &[i32], take: usize) -> Self {
        values.iter().take(take).fold(self, |s, &v| s.u16(v))
    }
    fn bs(self, values: &[i32], take: usize) -> Self {
        values.iter().take(take).fold(self, |s, &v| s.b(v))
    }
}

impl WandEffectSettings {
    pub fn defaults(effect: NanlinkEffect) -> Self {
        use WandEffectSettings as W;
        let palette = vec![0, 30, 60, 90, 120, 150];
        match effect {
            NanlinkEffect::HueLoop => W::HueLoop { hues: [0, 360], saturation: 100, seconds: 8, direction: 2, add_on: 1 },
            NanlinkEffect::Flash => W::Flash {
                color_mode: 1, kelvin: 5600, green_magenta: 0, hue: 0, saturation: 100, interval_ms: 1000, ratio: 50, pause: 1,
            },
            NanlinkEffect::Pulse => W::Pulse { color_mode: 1, kelvin: 5600, green_magenta: 0, hue: 0, saturation: 100, rate: 40 },
            NanlinkEffect::Storm => W::Storm { trigger: 1, kelvin: 5600, interval: (2, 6), flashes: (3, 6), pause: 1 },
            NanlinkEffect::Police => W::Police { color: 4, flashes: 2, speed: 50 },
            NanlinkEffect::Tv => W::Tv {
                color_mode: 1, kelvin: 5600, green_magenta: 0, hue: 0, saturation: 100,
                kelvin_offset: 600, hue_offset: 60, speed: 50, brightness: (0, 40),
            },
            NanlinkEffect::Paparazzi => W::Paparazzi { kelvin: 5600, green_magenta: 0, speed: 50 },
            NanlinkEffect::Fire => W::Fire {
                color_mode: 1, kelvin: 2700, green_magenta: 0, hue: 0, saturation: 100,
                kelvin_offset: 600, hue_offset: 60, speed: 50, brightness: (0, 40), flicker: 1,
            },
            NanlinkEffect::Party => W::Party { source: 7, count: 9, speed: 50, saturation: 100, hues: palette, saturations: vec![100; 7] },
            NanlinkEffect::BadBulb => W::BadBulb {
                color_mode: 1, kelvin: 5600, green_magenta: 0, hue: 0, saturation: 100, intensity: 50, speed: 50,
            },
            NanlinkEffect::Firework => W::Firework {
                source: 7, count: 9, speed: 50, afterglow: 50, kelvin: 5600, green_magenta: 0,
                kelvin_offset: 600, saturation: 100, hues: palette, saturations: vec![100; 7],
            },
            NanlinkEffect::Explosion => W::Explosion {
                trigger: 1, color_mode: 1, kelvin: 5600, green_magenta: 0, hue: 0, saturation: 100, speed: 50, afterglow: 50,
            },
        }
    }

    pub fn encode(&self) -> Vec<u8> {
        use WandEffectSettings as W;
        let s = Bytes(Vec::new());
        // Shared colour header: mode, kelvin, green/magenta, hue, saturation.
        let color = |s: Bytes, mode: i32, k: i32, gm: i32, hue: i32, sat: i32| s.b(mode).u16(k).u16(gm & 0xFFFF).u16(hue).b(sat);
        let out = match self {
            W::HueLoop { hues, saturation, seconds, direction, add_on } => s
                .u16(hues[0]).u16(hues[1]).b(*saturation).b(*seconds).b(*direction).b(*add_on)
                .u16(1000).b(50).b(40).b(50),
            W::Flash { color_mode, kelvin, green_magenta, hue, saturation, interval_ms, ratio, pause } => {
                color(s, *color_mode, *kelvin, *green_magenta, *hue, *saturation).u16(*interval_ms).b(*ratio).b(*pause)
            }
            W::Pulse { color_mode, kelvin, green_magenta, hue, saturation, rate } => {
                color(s, *color_mode, *kelvin, *green_magenta, *hue, *saturation).b(*rate)
            }
            W::Storm { trigger, kelvin, interval, flashes, pause } => s
                .b(*trigger).u16(*kelvin).b(interval.0).b(interval.1).b(flashes.0).b(flashes.1).b(*pause),
            W::Police { color, flashes, speed } => s.b(*color).b(*flashes).b(*speed),
            W::Tv { color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed, brightness } => {
                color(s, *color_mode, *kelvin, *green_magenta, *hue, *saturation)
                    .u16(*kelvin_offset).u16(*hue_offset).b(*speed).b(brightness.0).b(brightness.1)
            }
            W::Paparazzi { kelvin, green_magenta, speed } => s.u16(*kelvin).u16(green_magenta & 0xFFFF).b(*speed),
            W::Fire { color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed, brightness, flicker } => {
                color(s, *color_mode, *kelvin, *green_magenta, *hue, *saturation)
                    .u16(*kelvin_offset).u16(*hue_offset).b(*speed).b(brightness.0).b(brightness.1).b(*flicker)
            }
            W::Party { source, count, speed, hues, saturations, .. } => {
                s.b(*source).b(*count).b(3).b(*speed).u16s(hues, 6).bs(saturations, 7)
            }
            W::BadBulb { color_mode, kelvin, green_magenta, hue, saturation, intensity, speed } => {
                color(s, *color_mode, *kelvin, *green_magenta, *hue, *saturation).b(*intensity).b(*speed)
            }
            W::Firework { source, count, speed, afterglow, kelvin, green_magenta, kelvin_offset, hues, saturations, .. } => s
                .b(*source).b(*count).b(3).b(*speed).b(*afterglow).u16(*kelvin).u16(green_magenta & 0xFFFF)
                .u16(*kelvin_offset).u16s(hues, 6).bs(saturations, 7),
            W::Explosion { trigger, color_mode, kelvin, green_magenta, hue, saturation, speed, afterglow } => {
                color(s.b(*trigger), *color_mode, *kelvin, *green_magenta, *hue, *saturation).b(*speed).b(*afterglow)
            }
        };
        out.0
    }
}
