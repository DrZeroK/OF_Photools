//! UniFFI surface of `lighthub-protocol` for Kotlin (and later Swift).
//!
//! Thin adapters only: fixed-size arrays become `Vec<u8>` (Kotlin `ByteArray`), tuples become
//! records, and protocol errors become `ProtocolException.InvalidArgument`. All logic lives in
//! the core crate.

use lighthub_protocol as core_protocol;
use lighthub_protocol::{
    effect, gcsync, godox, jinbei, ltf, lumin, lyd, nanlink, sidus, sjty, ulanzi, viltrox, wftx, yongnuo, zhiyun,
};

uniffi::setup_scaffolding!();

#[derive(Debug, uniffi::Error)]
#[uniffi(flat_error)]
pub enum ProtocolError {
    InvalidArgument(String),
}

impl std::fmt::Display for ProtocolError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::InvalidArgument(m) => f.write_str(m),
        }
    }
}

type R<T> = Result<T, ProtocolError>;

fn ok<T>(r: core_protocol::Result<T>) -> R<T> {
    r.map_err(|e| ProtocolError::InvalidArgument(e.0.to_string()))
}

fn invalid<T>(message: &str) -> R<T> {
    Err(ProtocolError::InvalidArgument(message.to_string()))
}

fn fixed<const N: usize>(bytes: &[u8], what: &str) -> R<[u8; N]> {
    match bytes.try_into() {
        Ok(a) => Ok(a),
        Err(_) => invalid(&format!("{what} must be {N} bytes")),
    }
}

// ------------------------------------------------------------------ shared types

/// Same variants and order as Kotlin `EffectType`; Kotlin maps by ordinal.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ProtocolEffect {
    Flash,
    FlashFast,
    TvScreen,
    Strobe1,
    Strobe2,
    Strobe3,
    GcM01,
    GcM02,
    GcM03,
    GcM04,
    GcM05,
    GcM06,
    GcM07,
    GcM08,
    GcM09,
    GcM10,
    GcM11,
    GcM12,
    GcM21,
    GcM22,
    GcM23,
    GcM24,
}

const PROTOCOL_EFFECTS: [ProtocolEffect; 22] = {
    use ProtocolEffect::*;
    [
        Flash, FlashFast, TvScreen, Strobe1, Strobe2, Strobe3, GcM01, GcM02, GcM03, GcM04, GcM05, GcM06,
        GcM07, GcM08, GcM09, GcM10, GcM11, GcM12, GcM21, GcM22, GcM23, GcM24,
    ]
};

impl From<ProtocolEffect> for effect::EffectType {
    fn from(e: ProtocolEffect) -> Self {
        effect::EffectType::ALL[e as usize]
    }
}

impl From<effect::EffectType> for ProtocolEffect {
    fn from(e: effect::EffectType) -> Self {
        PROTOCOL_EFFECTS[e as usize]
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct IntPair {
    pub first: i32,
    pub second: i32,
}

// ------------------------------------------------------------------ gcsync

#[uniffi::export]
pub fn gcsync_build(seq: i32, address: Vec<u8>, group: i32, cmd: i32, params: Vec<u8>) -> R<Vec<u8>> {
    Ok(gcsync::build(seq, &fixed(&address, "address")?, group, cmd, &fixed(&params, "params")?).to_vec())
}

#[uniffi::export]
pub fn gcsync_bind(seq: i32, address: Vec<u8>, group: i32) -> R<Vec<u8>> {
    Ok(gcsync::bind(seq, &fixed(&address, "address")?, group).to_vec())
}

#[uniffi::export]
pub fn gcsync_unbind(seq: i32, address: Vec<u8>, group: i32) -> R<Vec<u8>> {
    Ok(gcsync::unbind(seq, &fixed(&address, "address")?, group).to_vec())
}

#[uniffi::export]
pub fn gcsync_on(seq: i32, address: Vec<u8>, group: i32) -> R<Vec<u8>> {
    Ok(gcsync::on(seq, &fixed(&address, "address")?, group).to_vec())
}

#[uniffi::export]
pub fn gcsync_off(seq: i32, address: Vec<u8>, group: i32) -> R<Vec<u8>> {
    Ok(gcsync::off(seq, &fixed(&address, "address")?, group).to_vec())
}

#[uniffi::export]
pub fn gcsync_brightness(seq: i32, address: Vec<u8>, group: i32, value: i32) -> R<Vec<u8>> {
    Ok(gcsync::brightness(seq, &fixed(&address, "address")?, group, value).to_vec())
}

#[uniffi::export]
pub fn gcsync_cct_step(kelvin: i32) -> i32 {
    gcsync::cct_step(kelvin)
}

#[uniffi::export]
pub fn gcsync_cct(seq: i32, address: Vec<u8>, group: i32, kelvin: i32) -> R<Vec<u8>> {
    Ok(gcsync::cct(seq, &fixed(&address, "address")?, group, kelvin).to_vec())
}

#[uniffi::export]
pub fn gcsync_hsi(seq: i32, address: Vec<u8>, group: i32, hue: i32, sat: i32, intensity: i32) -> R<Vec<u8>> {
    Ok(gcsync::hsi(seq, &fixed(&address, "address")?, group, hue, sat, intensity).to_vec())
}

#[uniffi::export]
pub fn gcsync_fx(seq: i32, address: Vec<u8>, group: i32, index: i32, brightness: i32, speed: i32) -> R<Vec<u8>> {
    Ok(ok(gcsync::fx(seq, &fixed(&address, "address")?, group, index, brightness, speed))?.to_vec())
}

#[uniffi::export]
pub fn gcsync_fx_color(seq: i32, address: Vec<u8>, group: i32, index: i32, brightness: i32, speed: i32) -> R<Vec<u8>> {
    Ok(ok(gcsync::fx_color(seq, &fixed(&address, "address")?, group, index, brightness, speed))?.to_vec())
}

#[uniffi::export]
pub fn gcsync_turbo(seq: i32, address: Vec<u8>, group: i32) -> R<Vec<u8>> {
    Ok(gcsync::turbo(seq, &fixed(&address, "address")?, group).to_vec())
}

#[uniffi::export]
pub fn gcsync_fan(seq: i32, address: Vec<u8>, group: i32, level: i32) -> R<Vec<u8>> {
    Ok(gcsync::fan(seq, &fixed(&address, "address")?, group, level).to_vec())
}

#[uniffi::export]
pub fn gcsync_address_from_hex(text: String) -> R<Vec<u8>> {
    Ok(ok(gcsync::address_from_hex(&text))?.to_vec())
}

/// Uppercase hex of any length (Kotlin `addressToHex` accepts any array).
#[uniffi::export]
pub fn gcsync_address_to_hex(address: Vec<u8>) -> String {
    core_protocol::hex(&address).to_uppercase()
}

// ------------------------------------------------------------------ godox

#[uniffi::export]
pub fn godox_crc8(data: Vec<u8>) -> i32 {
    godox::crc8(&data) as i32
}

#[uniffi::export]
pub fn godox_power(on: bool) -> Vec<u8> {
    godox::power(on).to_vec()
}

#[uniffi::export]
pub fn godox_cct(brightness: i32, decimal: i32, kelvin: i32, tint: i32) -> Vec<u8> {
    godox::cct(brightness, decimal, kelvin, tint).to_vec()
}

#[uniffi::export]
pub fn godox_hsi(brightness: i32, decimal: i32, hue: i32, saturation: i32) -> Vec<u8> {
    godox::hsi(brightness, decimal, hue, saturation).to_vec()
}

#[uniffi::export]
pub fn godox_brightness_pair(brightness: i32, fractional: bool) -> IntPair {
    let (first, second) = godox::brightness_pair(brightness, fractional);
    IntPair { first, second }
}

// ------------------------------------------------------------------ jinbei / lumin / viltrox

#[uniffi::export]
pub fn jinbei_power(on: bool) -> Vec<u8> {
    jinbei::power(on)
}

#[uniffi::export]
pub fn jinbei_brightness(percent: i32) -> Vec<u8> {
    jinbei::brightness(percent)
}

#[uniffi::export]
pub fn jinbei_cct(kelvin: i32) -> Vec<u8> {
    jinbei::cct(kelvin)
}

#[uniffi::export]
pub fn jinbei_tint(tint: i32) -> Vec<u8> {
    jinbei::tint(tint)
}

#[uniffi::export]
pub fn jinbei_hsi(hue: i32, saturation: i32) -> Vec<u8> {
    jinbei::hsi(hue, saturation)
}

#[uniffi::export]
pub fn jinbei_mode(mode: i32) -> Vec<u8> {
    jinbei::mode(mode)
}

#[uniffi::export]
pub fn lumin_power(on: bool) -> Vec<u8> {
    lumin::power(on)
}

#[uniffi::export]
pub fn lumin_cct(kelvin: i32, tint: i32) -> Vec<u8> {
    lumin::cct(kelvin, tint)
}

#[uniffi::export]
pub fn lumin_hsi(hue: i32, saturation: i32) -> Vec<u8> {
    lumin::hsi(hue, saturation)
}

#[uniffi::export]
pub fn lumin_brightness(brightness: i32, mode: i32) -> Vec<u8> {
    lumin::brightness(brightness, mode)
}

#[uniffi::export]
pub fn viltrox_control(on: bool, brightness_percent: i32, kelvin: i32, tint: i32) -> Vec<u8> {
    viltrox::control(on, brightness_percent, kelvin, tint).to_vec()
}

// ------------------------------------------------------------------ nanlink

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct NanlinkProtocolInfo {
    pub channel: i32,
    pub light_type: i32,
    pub device_id: String,
    pub version: i32,
}

impl From<NanlinkProtocolInfo> for nanlink::NanlinkProtocol {
    fn from(p: NanlinkProtocolInfo) -> Self {
        Self { channel: p.channel, light_type: p.light_type, device_id: p.device_id, version: p.version }
    }
}

/// Same variants and order as Kotlin `NanlinkEffect`; Kotlin maps by ordinal.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum WandEffect {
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

impl From<WandEffect> for nanlink::NanlinkEffect {
    fn from(e: WandEffect) -> Self {
        nanlink::NanlinkEffect::ALL[e as usize]
    }
}

/// Kotlin `WandEffectSettings`; inclusive ranges are split into `*_first` / `*_last`.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum WandSettings {
    HueLoop { hue_from: i32, hue_to: i32, saturation: i32, seconds: i32, direction: i32, add_on: i32 },
    Flash { color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, interval_ms: i32, ratio: i32, pause: i32 },
    Pulse { color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, rate: i32 },
    Storm { trigger: i32, kelvin: i32, interval_first: i32, interval_last: i32, flashes_first: i32, flashes_last: i32, pause: i32 },
    Police { color: i32, flashes: i32, speed: i32 },
    Tv {
        color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32,
        kelvin_offset: i32, hue_offset: i32, speed: i32, brightness_first: i32, brightness_last: i32,
    },
    Paparazzi { kelvin: i32, green_magenta: i32, speed: i32 },
    Fire {
        color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, kelvin_offset: i32,
        hue_offset: i32, speed: i32, brightness_first: i32, brightness_last: i32, flicker: i32,
    },
    Party { source: i32, count: i32, speed: i32, saturation: i32, hues: Vec<i32>, saturations: Vec<i32> },
    BadBulb { color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, intensity: i32, speed: i32 },
    Firework {
        source: i32, count: i32, speed: i32, afterglow: i32, kelvin: i32, green_magenta: i32,
        kelvin_offset: i32, saturation: i32, hues: Vec<i32>, saturations: Vec<i32>,
    },
    Explosion { trigger: i32, color_mode: i32, kelvin: i32, green_magenta: i32, hue: i32, saturation: i32, speed: i32, afterglow: i32 },
}

impl From<WandSettings> for nanlink::WandEffectSettings {
    fn from(s: WandSettings) -> Self {
        use nanlink::WandEffectSettings as W;
        match s {
            WandSettings::HueLoop { hue_from, hue_to, saturation, seconds, direction, add_on } => {
                W::HueLoop { hues: [hue_from, hue_to], saturation, seconds, direction, add_on }
            }
            WandSettings::Flash { color_mode, kelvin, green_magenta, hue, saturation, interval_ms, ratio, pause } => {
                W::Flash { color_mode, kelvin, green_magenta, hue, saturation, interval_ms, ratio, pause }
            }
            WandSettings::Pulse { color_mode, kelvin, green_magenta, hue, saturation, rate } => {
                W::Pulse { color_mode, kelvin, green_magenta, hue, saturation, rate }
            }
            WandSettings::Storm { trigger, kelvin, interval_first, interval_last, flashes_first, flashes_last, pause } => W::Storm {
                trigger, kelvin, interval: (interval_first, interval_last), flashes: (flashes_first, flashes_last), pause,
            },
            WandSettings::Police { color, flashes, speed } => W::Police { color, flashes, speed },
            WandSettings::Tv {
                color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed, brightness_first, brightness_last,
            } => W::Tv {
                color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed,
                brightness: (brightness_first, brightness_last),
            },
            WandSettings::Paparazzi { kelvin, green_magenta, speed } => W::Paparazzi { kelvin, green_magenta, speed },
            WandSettings::Fire {
                color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed,
                brightness_first, brightness_last, flicker,
            } => W::Fire {
                color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed,
                brightness: (brightness_first, brightness_last), flicker,
            },
            WandSettings::Party { source, count, speed, saturation, hues, saturations } => {
                W::Party { source, count, speed, saturation, hues, saturations }
            }
            WandSettings::BadBulb { color_mode, kelvin, green_magenta, hue, saturation, intensity, speed } => {
                W::BadBulb { color_mode, kelvin, green_magenta, hue, saturation, intensity, speed }
            }
            WandSettings::Firework {
                source, count, speed, afterglow, kelvin, green_magenta, kelvin_offset, saturation, hues, saturations,
            } => W::Firework { source, count, speed, afterglow, kelvin, green_magenta, kelvin_offset, saturation, hues, saturations },
            WandSettings::Explosion { trigger, color_mode, kelvin, green_magenta, hue, saturation, speed, afterglow } => {
                W::Explosion { trigger, color_mode, kelvin, green_magenta, hue, saturation, speed, afterglow }
            }
        }
    }
}

#[uniffi::export]
pub fn nanlink_usr_command(payload: Vec<u8>) -> Vec<u8> {
    nanlink::usr_command(&payload)
}

#[uniffi::export]
pub fn nanlink_protocol_from_uuid(uuid: String) -> R<NanlinkProtocolInfo> {
    let p = ok(nanlink::NanlinkProtocol::from_uuid(&uuid))?;
    Ok(NanlinkProtocolInfo { channel: p.channel, light_type: p.light_type, device_id: p.device_id, version: p.version })
}

#[uniffi::export]
pub fn nanlink_wand_cct_mode(protocol: NanlinkProtocolInfo) -> bool {
    nanlink::NanlinkProtocol::from(protocol).wand_cct_mode()
}

#[uniffi::export]
pub fn nanlink_brightness(roll: i32, percent: i32, protocol: NanlinkProtocolInfo, mode: i32) -> Vec<u8> {
    nanlink::brightness(roll, percent, &protocol.into(), mode)
}

#[uniffi::export]
pub fn nanlink_cct(roll: i32, kelvin: i32, protocol: NanlinkProtocolInfo) -> Vec<u8> {
    nanlink::cct(roll, kelvin, &protocol.into())
}

#[uniffi::export]
pub fn nanlink_tint(roll: i32, value: i32, protocol: NanlinkProtocolInfo) -> Vec<u8> {
    nanlink::tint(roll, value, &protocol.into())
}

#[uniffi::export]
pub fn nanlink_cct_standard(roll: i32, percent: i32, kelvin: i32, protocol: NanlinkProtocolInfo, tint: i32) -> Vec<u8> {
    nanlink::cct_standard(roll, percent, kelvin, &protocol.into(), tint)
}

#[uniffi::export]
pub fn nanlink_hsi(roll: i32, percent: i32, hue: i32, saturation: i32, protocol: NanlinkProtocolInfo) -> Vec<u8> {
    nanlink::hsi(roll, percent, hue, saturation, &protocol.into())
}

#[uniffi::export]
pub fn nanlink_fade(roll: i32, percent: i32, seconds: i32, protocol: NanlinkProtocolInfo) -> Vec<u8> {
    nanlink::fade(roll, percent, seconds, &protocol.into())
}

#[uniffi::export]
pub fn nanlink_effect(roll: i32, percent: i32, effect: WandEffect, settings: WandSettings, protocol: NanlinkProtocolInfo) -> Vec<u8> {
    nanlink::effect(roll, percent, effect.into(), &settings.into(), &protocol.into())
}

#[uniffi::export]
pub fn nanlink_effect_values(effect: WandEffect, percent: i32, settings: WandSettings) -> Vec<u8> {
    nanlink::NanlinkEffect::from(effect).values(percent, &settings.into())
}

#[uniffi::export]
pub fn wand_settings_encode(settings: WandSettings) -> Vec<u8> {
    nanlink::WandEffectSettings::from(settings).encode()
}

// ------------------------------------------------------------------ sidus

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct BitField {
    pub value: i32,
    pub width: i32,
}

fn payload(r: core_protocol::Result<sidus::Payload>) -> R<Vec<u8>> {
    Ok(ok(r)?.to_vec())
}

#[uniffi::export]
pub fn sidus_pack(fields: Vec<BitField>) -> R<Vec<u8>> {
    if fields.iter().any(|f| f.width < 0) {
        return invalid("bit width must not be negative");
    }
    payload(sidus::pack(fields.iter().map(|f| (f.value, f.width as u32))))
}

#[uniffi::export]
pub fn sidus_on_off(on: bool) -> R<Vec<u8>> {
    payload(sidus::on_off(on))
}

#[uniffi::export]
pub fn sidus_brightness(intensity: i32, value_mode: i32) -> R<Vec<u8>> {
    payload(sidus::brightness(intensity, value_mode))
}

#[uniffi::export]
pub fn sidus_cct(intensity: i32, kelvin: i32, gm: i32, gm_flag: i32, sleep_mode: i32) -> R<Vec<u8>> {
    payload(sidus::cct(intensity, kelvin, gm, gm_flag, sleep_mode))
}

#[uniffi::export]
pub fn sidus_hsi(intensity: i32, hue: i32, saturation: i32, kelvin: i32, gm: i32, gm_flag: i32, sleep_mode: i32) -> R<Vec<u8>> {
    payload(sidus::hsi(intensity, hue, saturation, kelvin, gm, gm_flag, sleep_mode))
}

#[uniffi::export]
pub fn sidus_fan_speed(mode: i32, fixture_speed: i32) -> R<Vec<u8>> {
    payload(sidus::fan_speed(mode, fixture_speed))
}

#[uniffi::export]
pub fn sidus_fan_query() -> R<Vec<u8>> {
    payload(sidus::fan_query())
}

#[uniffi::export]
pub fn sidus_sleep(mode: i32) -> R<Vec<u8>> {
    payload(sidus::sleep(mode))
}

#[uniffi::export]
pub fn sidus_standby(mode: i32) -> R<Vec<u8>> {
    payload(sidus::standby(mode))
}

#[uniffi::export]
pub fn sidus_effect_off() -> R<Vec<u8>> {
    payload(sidus::effect_off())
}

#[uniffi::export]
pub fn sidus_query(cmd: i32) -> R<Vec<u8>> {
    payload(sidus::query(cmd))
}

#[uniffi::export]
pub fn sidus_get_power() -> R<Vec<u8>> {
    payload(sidus::get_power())
}

#[uniffi::export]
pub fn sidus_command_type(params: Vec<u8>) -> i32 {
    sidus::command_type(&params)
}

#[uniffi::export]
pub fn sidus_opera_type(params: Vec<u8>) -> i32 {
    sidus::opera_type(&params)
}

// ------------------------------------------------------------------ sjty

#[uniffi::export]
pub fn sjty_build(cmd: i32, params: Vec<i32>) -> R<Vec<u8>> {
    Ok(ok(sjty::build(cmd, &params))?.to_vec())
}

#[uniffi::export]
pub fn sjty_power(on: bool) -> Vec<u8> {
    sjty::power(on).to_vec()
}

#[uniffi::export]
pub fn sjty_brightness(value: i32) -> Vec<u8> {
    sjty::brightness(value).to_vec()
}

#[uniffi::export]
pub fn sjty_cct(progress: i32) -> Vec<u8> {
    sjty::cct(progress).to_vec()
}

#[uniffi::export]
pub fn sjty_green_magenta(value: i32) -> Vec<u8> {
    sjty::green_magenta(value).to_vec()
}

#[uniffi::export]
pub fn sjty_query() -> Vec<u8> {
    sjty::query().to_vec()
}

// ------------------------------------------------------------------ ulanzi

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct UlanziStatusRecord {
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

#[uniffi::export]
pub fn ulanzi_frame(opcode: i32, payload: Vec<i32>) -> Vec<u8> {
    ulanzi::frame(opcode, &payload)
}

#[uniffi::export]
pub fn ulanzi_query() -> Vec<u8> {
    ulanzi::query()
}

#[uniffi::export]
pub fn ulanzi_power(on: bool) -> Vec<u8> {
    ulanzi::power(on)
}

#[uniffi::export]
pub fn ulanzi_mode(mode: i32) -> Vec<u8> {
    ulanzi::mode(mode)
}

#[uniffi::export]
pub fn ulanzi_brightness(percent: i32) -> Vec<u8> {
    ulanzi::brightness(percent)
}

#[uniffi::export]
pub fn ulanzi_cct(kelvin: i32) -> Vec<u8> {
    ulanzi::cct(kelvin)
}

#[uniffi::export]
pub fn ulanzi_hsi(hue: i32, saturation: i32) -> Vec<u8> {
    ulanzi::hsi(hue, saturation)
}

#[uniffi::export]
pub fn ulanzi_tint(tint: i32) -> Vec<u8> {
    ulanzi::tint(tint)
}

#[uniffi::export]
pub fn ulanzi_parse_status(data: Vec<u8>) -> Option<UlanziStatusRecord> {
    ulanzi::parse_status(&data).map(|s| UlanziStatusRecord {
        power: s.power,
        brightness: s.brightness,
        kelvin: s.kelvin,
        hue: s.hue,
        saturation: s.saturation,
        effect_code: s.effect_code,
        supports_tint: s.supports_tint,
        tint: s.tint,
        min_kelvin: s.min_kelvin,
        max_kelvin: s.max_kelvin,
        brightness_max: s.brightness_max,
    })
}

#[uniffi::export]
pub fn ulanzi_mode_of(effect_code: i32) -> Option<i32> {
    ulanzi::mode_of(effect_code)
}

// ------------------------------------------------------------------ yongnuo

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct YongnuoStatusRecord {
    pub channel: i32,
    pub product_code: i32,
}

#[uniffi::export]
pub fn yongnuo_query() -> Vec<u8> {
    yongnuo::query().to_vec()
}

#[uniffi::export]
pub fn yongnuo_power(channel: i32, on: bool) -> Vec<u8> {
    yongnuo::power(channel, on).to_vec()
}

#[uniffi::export]
pub fn yongnuo_cct(channel: i32, kelvin: i32, percent: i32, tenths: i32, decimal: bool) -> Vec<u8> {
    yongnuo::cct(channel, kelvin, percent, tenths, decimal).to_vec()
}

#[uniffi::export]
pub fn yongnuo_hsi(channel: i32, hue: i32, saturation: i32, percent: i32) -> Vec<u8> {
    yongnuo::hsi(channel, hue, saturation, percent).to_vec()
}

#[uniffi::export]
pub fn yongnuo_tint(channel: i32, correction: i32) -> Vec<u8> {
    yongnuo::tint(channel, correction).to_vec()
}

#[uniffi::export]
pub fn yongnuo_parse_status(data: Vec<u8>) -> Option<YongnuoStatusRecord> {
    yongnuo::parse_status(&data).map(|s| YongnuoStatusRecord { channel: s.channel, product_code: s.product_code })
}

// ------------------------------------------------------------------ ltf

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct LtfSnapshot {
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

impl From<LtfSnapshot> for ltf::Snapshot {
    fn from(s: LtfSnapshot) -> Self {
        Self {
            mode: s.mode,
            modsub: s.modsub,
            brightness: s.brightness,
            kelvin: s.kelvin,
            hue: s.hue,
            saturation: s.saturation,
            flashmod: s.flashmod,
            tnum: s.tnum,
            freq: s.freq,
        }
    }
}

#[uniffi::export]
pub fn ltf_effect_modsub(effect: ProtocolEffect) -> i32 {
    ltf::effect_modsub(effect.into())
}

#[uniffi::export]
pub fn ltf_effect_from_modsub(modsub: i32) -> Option<ProtocolEffect> {
    ltf::effect_from_modsub(modsub).map(Into::into)
}

#[uniffi::export]
pub fn ltf_check(cmd: i32, data: Vec<i32>) -> i32 {
    ltf::check(cmd, &data)
}

#[uniffi::export]
pub fn ltf_light(area: i32, brightness: i32) -> R<Vec<u8>> {
    ok(ltf::light(area, brightness))
}

#[uniffi::export]
pub fn ltf_rgb_switch(area: i32, on: i32) -> Vec<u8> {
    ltf::rgb_switch(area, on)
}

#[uniffi::export]
pub fn ltf_device_switch(area: i32, on: i32) -> Vec<u8> {
    ltf::device_switch(area, on)
}

#[uniffi::export]
pub fn ltf_palette(area: i32, r: i32, g: i32, b: i32) -> Vec<u8> {
    ltf::palette(area, r, g, b)
}

#[uniffi::export]
pub fn ltf_speed(area: i32, value: i32) -> Vec<u8> {
    ltf::speed(area, value)
}

#[uniffi::export]
pub fn ltf_mic(area: i32, value: i32) -> Vec<u8> {
    ltf::mic(area, value)
}

#[uniffi::export]
pub fn ltf_open() -> Vec<u8> {
    ltf::open()
}

#[uniffi::export]
pub fn ltf_close() -> Vec<u8> {
    ltf::close()
}

#[uniffi::export]
pub fn ltf_state_frame(snapshot: LtfSnapshot, mode: i32) -> Vec<u8> {
    ltf::state_frame_snapshot(&snapshot.into(), mode).to_vec()
}

#[uniffi::export]
pub fn ltf_brightness_frame(snapshot: LtfSnapshot, value: i32, active_mode: i32) -> R<Vec<u8>> {
    Ok(ok(ltf::brightness_frame(&snapshot.into(), value, active_mode))?.to_vec())
}

#[uniffi::export]
pub fn ltf_parse(bytes: Vec<u8>) -> Option<LtfSnapshot> {
    ltf::parse(&bytes).map(|s| LtfSnapshot {
        mode: s.mode,
        modsub: s.modsub,
        brightness: s.brightness,
        kelvin: s.kelvin,
        hue: s.hue,
        saturation: s.saturation,
        flashmod: s.flashmod,
        tnum: s.tnum,
        freq: s.freq,
    })
}

// ------------------------------------------------------------------ lyd

/// Same order as Kotlin `LydFrame.Mode`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum LydMode {
    Cct,
    Hsi,
    Fx,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct LydState {
    pub power: bool,
    pub brightness: i32,
    pub mode: LydMode,
    pub kelvin: i32,
    pub hue: i32,
    pub saturation: i32,
    pub effect: ProtocolEffect,
}

#[uniffi::export]
pub fn lyd_temperature(kelvin: i32) -> i32 {
    lyd::temperature(kelvin)
}

#[uniffi::export]
pub fn lyd_effect_id(effect: ProtocolEffect) -> i32 {
    lyd::effect_id(effect.into())
}

/// The channel is not re-checked here: Kotlin `LydAddress` validates it on construction.
#[uniffi::export]
pub fn lyd_encode(channel: i32, group: String, state: LydState) -> R<Vec<u8>> {
    let Some(group) = group.chars().next() else { return invalid("group must be A..F") };
    let mode = match state.mode {
        LydMode::Cct => lyd::Mode::Cct,
        LydMode::Hsi => lyd::Mode::Hsi,
        LydMode::Fx => lyd::Mode::Fx,
    };
    let state = lyd::State {
        power: state.power,
        brightness: state.brightness,
        mode,
        kelvin: state.kelvin,
        hue: state.hue,
        saturation: state.saturation,
        effect: state.effect.into(),
    };
    Ok(ok(lyd::encode(&lyd::LydAddress { channel, group }, &state))?.to_vec())
}

// ------------------------------------------------------------------ wftx

/// `padding` supplies the random tail bytes in order (the caller's RNG); missing bytes become 0.
fn filler(padding: Vec<u8>) -> impl FnMut() -> u8 {
    let mut it = padding.into_iter();
    move || it.next().unwrap_or(0)
}

#[uniffi::export]
pub fn wftx_encode(pid: i32, seq: i32, tag: i32, value: Vec<u8>, product_id: Vec<u8>, padding: Vec<u8>) -> R<Vec<u8>> {
    let product: [u8; 4] = fixed(&product_id, "PRODUCT_ID")?;
    Ok(ok(wftx::encode(pid, seq, tag, &value, &product, filler(padding)))?.to_vec())
}

#[uniffi::export]
pub fn wftx_power(pid: i32, seq: i32, on: bool, padding: Vec<u8>) -> Vec<u8> {
    wftx::power(pid, seq, on, filler(padding)).to_vec()
}

#[uniffi::export]
pub fn wftx_brightness(pid: i32, seq: i32, percent: i32, padding: Vec<u8>) -> Vec<u8> {
    wftx::brightness(pid, seq, percent, filler(padding)).to_vec()
}

#[uniffi::export]
pub fn wftx_cct(pid: i32, seq: i32, kelvin: i32, padding: Vec<u8>) -> Vec<u8> {
    wftx::cct(pid, seq, kelvin, filler(padding)).to_vec()
}

#[uniffi::export]
pub fn wftx_pair(pid: i32, seq: i32, padding: Vec<u8>) -> Vec<u8> {
    wftx::pair(pid, seq, filler(padding)).to_vec()
}

#[uniffi::export]
pub fn wftx_cct_percent(kelvin: i32) -> i32 {
    wftx::cct_percent(kelvin)
}

#[uniffi::export]
pub fn wftx_pid_from_hex(text: String) -> Option<i32> {
    wftx::pid_from_hex(&text)
}

#[uniffi::export]
pub fn wftx_pid_to_hex(pid: i32) -> String {
    wftx::pid_to_hex(pid)
}

// ------------------------------------------------------------------ zhiyun

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ZhiyunFrameRecord {
    pub frame_type: i32,
    pub sequence: i32,
    pub command: i32,
    pub payload: Vec<u8>,
}

impl From<ZhiyunFrameRecord> for zhiyun::Frame {
    fn from(f: ZhiyunFrameRecord) -> Self {
        Self { frame_type: f.frame_type, sequence: f.sequence, command: f.command, payload: f.payload }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ZhiyunParseResult {
    pub rest: Vec<u8>,
    pub frames: Vec<ZhiyunFrameRecord>,
}

#[uniffi::export]
pub fn zhiyun_crc16(bytes: Vec<u8>) -> i32 {
    zhiyun::crc16(&bytes) as i32
}

#[uniffi::export]
pub fn zhiyun_encode(sequence: i32, command: i32, payload: Vec<u8>) -> Vec<u8> {
    zhiyun::encode(sequence, command, &payload)
}

#[uniffi::export]
pub fn zhiyun_query_device_info(sequence: i32) -> Vec<u8> {
    zhiyun::query_device_info(sequence)
}

#[uniffi::export]
pub fn zhiyun_query_device_id(sequence: i32) -> Vec<u8> {
    zhiyun::query_device_id(sequence)
}

#[uniffi::export]
pub fn zhiyun_query(sequence: i32, command: i32, target: i32) -> Vec<u8> {
    zhiyun::query(sequence, command, target)
}

#[uniffi::export]
pub fn zhiyun_brightness(sequence: i32, target: i32, percent: f64) -> Vec<u8> {
    zhiyun::brightness(sequence, target, percent)
}

#[uniffi::export]
pub fn zhiyun_temperature(sequence: i32, target: i32, kelvin: i32) -> Vec<u8> {
    zhiyun::temperature(sequence, target, kelvin)
}

#[uniffi::export]
pub fn zhiyun_parse(remainder: Vec<u8>, chunk: Vec<u8>) -> ZhiyunParseResult {
    let (rest, frames) = zhiyun::parse(&remainder, &chunk);
    let frames = frames
        .into_iter()
        .map(|f| ZhiyunFrameRecord { frame_type: f.frame_type, sequence: f.sequence, command: f.command, payload: f.payload })
        .collect();
    ZhiyunParseResult { rest, frames }
}

#[uniffi::export]
pub fn zhiyun_read_device_id(frame: ZhiyunFrameRecord) -> Option<i32> {
    zhiyun::read_device_id(&frame.into())
}

#[uniffi::export]
pub fn zhiyun_read_device_info(frame: ZhiyunFrameRecord) -> Option<String> {
    zhiyun::read_device_info(&frame.into())
}

#[uniffi::export]
pub fn zhiyun_read_brightness(frame: ZhiyunFrameRecord, target: i32) -> Option<f64> {
    zhiyun::read_brightness(&frame.into(), target)
}

#[uniffi::export]
pub fn zhiyun_read_temperature(frame: ZhiyunFrameRecord, target: i32) -> Option<i32> {
    zhiyun::read_temperature(&frame.into(), target)
}

#[uniffi::export]
pub fn zhiyun_normalize_kelvin(kelvin: i32) -> i32 {
    zhiyun::normalize_kelvin(kelvin)
}

#[uniffi::export]
pub fn zhiyun_normalize_brightness(percent: i32) -> i32 {
    zhiyun::normalize_brightness(percent)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn effect_tables_line_up() {
        for (i, e) in effect::EffectType::ALL.into_iter().enumerate() {
            assert_eq!(ProtocolEffect::from(e) as usize, i);
            assert_eq!(effect::EffectType::from(PROTOCOL_EFFECTS[i]), e);
        }
        assert_eq!(nanlink::NanlinkEffect::from(WandEffect::Explosion), nanlink::NanlinkEffect::Explosion);
        assert_eq!(nanlink::NanlinkEffect::from(WandEffect::HueLoop), nanlink::NanlinkEffect::HueLoop);
    }
}

// ------------------------------------------------------------------ catalog

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ProductOptionRecord {
    pub model: String,
    pub detail: String,
    /// Kotlin `Capability` names, in enum order.
    pub capabilities: Vec<String>,
    pub min_kelvin: i32,
    pub max_kelvin: i32,
    pub name_prefix: Option<String>,
}

fn product_option(o: &lighthub_protocol::catalog::ProductOption) -> ProductOptionRecord {
    ProductOptionRecord {
        model: o.model.to_string(),
        detail: o.detail.to_string(),
        capabilities: o.capabilities.iter().map(|c| c.name().to_string()).collect(),
        min_kelvin: o.min_kelvin,
        max_kelvin: o.max_kelvin,
        name_prefix: o.name_prefix.map(str::to_string),
    }
}

/// Products of a brand, by Kotlin `Brand` name.
#[uniffi::export]
pub fn catalog_of(brand: String) -> Vec<ProductOptionRecord> {
    lighthub_protocol::catalog::of(&brand).iter().map(product_option).collect()
}

#[uniffi::export]
pub fn catalog_single(brand: String) -> Option<ProductOptionRecord> {
    lighthub_protocol::catalog::single(&brand).as_ref().map(product_option)
}

#[uniffi::export]
pub fn catalog_lyd_mode2() -> Vec<ProductOptionRecord> {
    lighthub_protocol::catalog::lyd_mode2().iter().map(product_option).collect()
}

#[uniffi::export]
pub fn catalog_default_lyd_mode2() -> ProductOptionRecord {
    product_option(&lighthub_protocol::catalog::default_lyd_mode2())
}

// ------------------------------------------------------------------ godox products

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct GodoxProductRecord {
    pub radio_id: String,
    pub model: String,
    pub min_kelvin: i32,
    pub max_kelvin: i32,
    pub min_tint: i32,
    pub max_tint: i32,
    pub supports_cct: bool,
    pub supports_color: bool,
    pub fractional_brightness: bool,
}

fn godox_product(p: godox::Product) -> GodoxProductRecord {
    GodoxProductRecord {
        radio_id: p.radio_id.to_string(),
        model: p.model.to_string(),
        min_kelvin: p.min_kelvin,
        max_kelvin: p.max_kelvin,
        min_tint: p.min_tint,
        max_tint: p.max_tint,
        supports_cct: p.supports_cct,
        supports_color: p.supports_color,
        fractional_brightness: p.fractional_brightness,
    }
}

#[uniffi::export]
pub fn godox_products() -> Vec<GodoxProductRecord> {
    godox::PRODUCTS.into_iter().map(godox_product).collect()
}

#[uniffi::export]
pub fn godox_fallback() -> GodoxProductRecord {
    godox_product(godox::FALLBACK)
}

#[uniffi::export]
pub fn godox_product_by_radio_id(radio_id: Option<String>) -> Option<GodoxProductRecord> {
    radio_id.as_deref().and_then(godox::product_by_radio_id).map(godox_product)
}

#[uniffi::export]
pub fn godox_product_by_model(model: Option<String>) -> Option<GodoxProductRecord> {
    model.as_deref().and_then(godox::product_by_model).map(godox_product)
}

#[uniffi::export]
pub fn godox_resolve_product(radio_id: Option<String>, model: Option<String>) -> GodoxProductRecord {
    godox_product(godox::resolve_product(radio_id.as_deref(), model.as_deref()))
}

// ------------------------------------------------------------------ broadcast pacing

/// Stateful air-time pacer for one-way broadcast commands; one per broadcasting driver.
#[derive(uniffi::Object)]
pub struct BroadcastPacer(std::sync::Mutex<lighthub_protocol::pacer::FramePacer>);

#[uniffi::export]
impl BroadcastPacer {
    #[uniffi::constructor]
    pub fn new(air_millis: i64) -> std::sync::Arc<Self> {
        std::sync::Arc::new(Self(std::sync::Mutex::new(lighthub_protocol::pacer::FramePacer::new(air_millis))))
    }

    /// How long to wait before putting `frame` on air.
    pub fn gap_before(&self, frame: Vec<u8>, now_millis: i64) -> R<i64> {
        ok(self.0.lock().unwrap_or_else(|e| e.into_inner()).gap_before(&frame, now_millis))
    }

    pub fn reset(&self) {
        self.0.lock().unwrap_or_else(|e| e.into_inner()).reset()
    }
}

// ------------------------------------------------------------------ wand defaults

impl From<nanlink::WandEffectSettings> for WandSettings {
    fn from(s: nanlink::WandEffectSettings) -> Self {
        use nanlink::WandEffectSettings as W;
        match s {
            W::HueLoop { hues, saturation, seconds, direction, add_on } => {
                Self::HueLoop { hue_from: hues[0], hue_to: hues[1], saturation, seconds, direction, add_on }
            }
            W::Flash { color_mode, kelvin, green_magenta, hue, saturation, interval_ms, ratio, pause } => {
                Self::Flash { color_mode, kelvin, green_magenta, hue, saturation, interval_ms, ratio, pause }
            }
            W::Pulse { color_mode, kelvin, green_magenta, hue, saturation, rate } => {
                Self::Pulse { color_mode, kelvin, green_magenta, hue, saturation, rate }
            }
            W::Storm { trigger, kelvin, interval, flashes, pause } => Self::Storm {
                trigger, kelvin, interval_first: interval.0, interval_last: interval.1,
                flashes_first: flashes.0, flashes_last: flashes.1, pause,
            },
            W::Police { color, flashes, speed } => Self::Police { color, flashes, speed },
            W::Tv { color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed, brightness } => Self::Tv {
                color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed,
                brightness_first: brightness.0, brightness_last: brightness.1,
            },
            W::Paparazzi { kelvin, green_magenta, speed } => Self::Paparazzi { kelvin, green_magenta, speed },
            W::Fire { color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed, brightness, flicker } => {
                Self::Fire {
                    color_mode, kelvin, green_magenta, hue, saturation, kelvin_offset, hue_offset, speed,
                    brightness_first: brightness.0, brightness_last: brightness.1, flicker,
                }
            }
            W::Party { source, count, speed, saturation, hues, saturations } => {
                Self::Party { source, count, speed, saturation, hues, saturations }
            }
            W::BadBulb { color_mode, kelvin, green_magenta, hue, saturation, intensity, speed } => {
                Self::BadBulb { color_mode, kelvin, green_magenta, hue, saturation, intensity, speed }
            }
            W::Firework { source, count, speed, afterglow, kelvin, green_magenta, kelvin_offset, saturation, hues, saturations } => {
                Self::Firework { source, count, speed, afterglow, kelvin, green_magenta, kelvin_offset, saturation, hues, saturations }
            }
            W::Explosion { trigger, color_mode, kelvin, green_magenta, hue, saturation, speed, afterglow } => {
                Self::Explosion { trigger, color_mode, kelvin, green_magenta, hue, saturation, speed, afterglow }
            }
        }
    }
}

/// The official default parameters of a wand effect (they encode to the factory frame).
#[uniffi::export]
pub fn wand_defaults(effect: WandEffect) -> WandSettings {
    nanlink::WandEffectSettings::defaults(effect.into()).into()
}

#[cfg(test)]
mod catalog_tests {
    use super::*;

    #[test]
    fn wand_defaults_round_trip() {
        for e in nanlink::NanlinkEffect::ALL {
            let core = nanlink::WandEffectSettings::defaults(e);
            let ffi: WandSettings = core.clone().into();
            assert_eq!(nanlink::WandEffectSettings::from(ffi), core, "{}", e.name());
        }
    }
}
