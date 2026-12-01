//! Phone app ↔ on-camera console protocol (plan option A: the console is a remote for the phone app,
//! which still talks to the lights). Transport-independent: frames can arrive split or concatenated,
//! so [split_frames] resyncs on the magic and checks the CRC. Spec: `docs/console-protocol.md`.
//!
//! ```text
//! 'L' 'H' | version | type | seq | payload length (LE16) | payload | CRC-16/XMODEM (LE16)
//! ```
//! The CRC covers `version ..= payload`.

use crate::effect::EffectType;
use crate::{zhiyun, InvalidArgument, Result};
use alloc::string::String;
use alloc::vec::Vec;

pub const MAGIC: [u8; 2] = *b"LH";
pub const VERSION: u8 = 1;
/// Largest payload accepted; a device list of ~30 lights fits.
pub const MAX_PAYLOAD: usize = 1024;
const HEADER: usize = 7;
const TRAILER: usize = 2;

pub const TYPE_HELLO: u8 = 0x01;
pub const TYPE_LIST_DEVICES: u8 = 0x02;
pub const TYPE_DEVICE_LIST: u8 = 0x03;
pub const TYPE_STATE: u8 = 0x04;
pub const TYPE_SET: u8 = 0x05;
pub const TYPE_ACK: u8 = 0x06;

/// Capability bits of [DeviceInfo::capabilities], in Kotlin `Capability` order.
pub const CAP_BRIGHTNESS: u8 = 1 << 0;
pub const CAP_CCT: u8 = 1 << 1;
pub const CAP_GM: u8 = 1 << 2;
pub const CAP_HSI: u8 = 1 << 3;
pub const CAP_FAN: u8 = 1 << 4;
pub const CAP_EFFECTS: u8 = 1 << 5;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Role {
    Phone = 0,
    Console = 1,
}

/// A light as the console lists it. `handle` is assigned by the phone and only valid for the session.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DeviceInfo {
    pub handle: u16,
    pub name: String,
    pub capabilities: u8,
    pub min_kelvin: u16,
    pub max_kelvin: u16,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Connection {
    Disconnected = 0,
    Connecting = 1,
    Connected = 2,
    Failed = 3,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Cct = 0,
    Hsi = 1,
    Effects = 2,
}

/// Current state of one light, pushed by the phone whenever it changes. `None` = not known yet.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DeviceState {
    pub handle: u16,
    pub connection: Connection,
    pub power: Option<bool>,
    /// 0..1000
    pub brightness: Option<u16>,
    pub kelvin: Option<u16>,
    /// 0..359
    pub hue: Option<u16>,
    /// 0..100
    pub saturation: Option<u8>,
    pub mode: Option<Mode>,
    pub effect: Option<EffectType>,
}

/// A change the console asks for; `None` fields are left as they are.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct SetCommand {
    pub handle: u16,
    pub power: Option<bool>,
    /// 0..1000
    pub brightness: Option<u16>,
    pub kelvin: Option<u16>,
    pub hue: Option<u16>,
    pub saturation: Option<u8>,
    pub effect: Option<EffectType>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AckStatus {
    Ok = 0,
    UnknownDevice = 1,
    NotConnected = 2,
    Unsupported = 3,
    Failed = 4,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Message {
    /// Sent by both sides after connecting; the name is shown to the user.
    Hello { role: Role, name: String },
    /// Console → phone: please send [Message::DeviceList].
    ListDevices,
    /// Phone → console.
    DeviceList(Vec<DeviceInfo>),
    /// Phone → console.
    State(DeviceState),
    /// Console → phone.
    Set(SetCommand),
    /// Phone → console: result of the frame with sequence `of_seq`.
    Ack { of_seq: u8, status: AckStatus },
}

// Wire sentinels for unknown values.
const NO_U16: u16 = 0xFFFF;
const NO_U8: u8 = 0xFF;

fn effect_code(e: Option<EffectType>) -> u8 {
    e.map_or(0, |e| e as u8 + 1)
}

fn effect_from(code: u8) -> Result<Option<EffectType>> {
    match code {
        0 => Ok(None),
        c => EffectType::ALL.get(c as usize - 1).copied().map(Some).ok_or(InvalidArgument("unknown effect")),
    }
}

struct Writer(Vec<u8>);

impl Writer {
    fn u8(&mut self, v: u8) {
        self.0.push(v);
    }
    fn u16(&mut self, v: u16) {
        self.0.extend_from_slice(&v.to_le_bytes());
    }
    fn text(&mut self, s: &str) -> Result<()> {
        let len = u8::try_from(s.len()).map_err(|_| InvalidArgument("text longer than 255 bytes"))?;
        self.u8(len);
        self.0.extend_from_slice(s.as_bytes());
        Ok(())
    }
}

struct Reader<'a>(&'a [u8]);

impl Reader<'_> {
    fn take(&mut self, n: usize) -> Result<&[u8]> {
        if self.0.len() < n {
            return Err(InvalidArgument("payload too short"));
        }
        let (head, rest) = self.0.split_at(n);
        self.0 = rest;
        Ok(head)
    }
    fn u8(&mut self) -> Result<u8> {
        Ok(self.take(1)?[0])
    }
    fn u16(&mut self) -> Result<u16> {
        let b = self.take(2)?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }
    fn text(&mut self) -> Result<String> {
        let len = self.u8()? as usize;
        let bytes = self.take(len)?;
        core::str::from_utf8(bytes).map(String::from).map_err(|_| InvalidArgument("text is not UTF-8"))
    }
    fn end(&self) -> Result<()> {
        if self.0.is_empty() { Ok(()) } else { Err(InvalidArgument("payload has trailing bytes")) }
    }
}

fn opt_u16(v: Option<u16>) -> u16 {
    v.unwrap_or(NO_U16)
}

fn some_u16(v: u16) -> Option<u16> {
    (v != NO_U16).then_some(v)
}

/// Encodes one frame.
pub fn encode(seq: u8, message: &Message) -> Result<Vec<u8>> {
    let mut p = Writer(Vec::new());
    let kind = match message {
        Message::Hello { role, name } => {
            p.u8(*role as u8);
            p.text(name)?;
            TYPE_HELLO
        }
        Message::ListDevices => TYPE_LIST_DEVICES,
        Message::DeviceList(devices) => {
            p.u8(u8::try_from(devices.len()).map_err(|_| InvalidArgument("more than 255 devices"))?);
            for d in devices {
                p.u16(d.handle);
                p.u8(d.capabilities);
                p.u16(d.min_kelvin);
                p.u16(d.max_kelvin);
                p.text(&d.name)?;
            }
            TYPE_DEVICE_LIST
        }
        Message::State(s) => {
            p.u16(s.handle);
            p.u8(s.connection as u8);
            p.u8(s.power.map_or(NO_U8, u8::from));
            p.u16(opt_u16(s.brightness));
            p.u16(opt_u16(s.kelvin));
            p.u16(opt_u16(s.hue));
            p.u8(s.saturation.unwrap_or(NO_U8));
            p.u8(s.mode.map_or(NO_U8, |m| m as u8));
            p.u8(effect_code(s.effect));
            TYPE_STATE
        }
        Message::Set(c) => {
            p.u16(c.handle);
            let mask = [c.power.is_some(), c.brightness.is_some(), c.kelvin.is_some(), c.hue.is_some(), c.saturation.is_some(), c.effect.is_some()]
                .iter()
                .enumerate()
                .fold(0u8, |m, (i, &set)| if set { m | 1 << i } else { m });
            p.u8(mask);
            p.u8(c.power.map_or(0, u8::from));
            p.u16(c.brightness.unwrap_or(0));
            p.u16(c.kelvin.unwrap_or(0));
            p.u16(c.hue.unwrap_or(0));
            p.u8(c.saturation.unwrap_or(0));
            p.u8(effect_code(c.effect));
            TYPE_SET
        }
        Message::Ack { of_seq, status } => {
            p.u8(*of_seq);
            p.u8(*status as u8);
            TYPE_ACK
        }
    };
    let payload = p.0;
    if payload.len() > MAX_PAYLOAD {
        return Err(InvalidArgument("payload too large"));
    }
    let mut out = Vec::with_capacity(HEADER + payload.len() + TRAILER);
    out.extend_from_slice(&MAGIC);
    out.extend_from_slice(&[VERSION, kind, seq]);
    out.extend_from_slice(&(payload.len() as u16).to_le_bytes());
    out.extend_from_slice(&payload);
    let crc = zhiyun::crc16(&out[2..]);
    out.extend_from_slice(&crc.to_le_bytes());
    Ok(out)
}

/// Decodes one complete frame (as returned by [split_frames]) into its sequence number and message.
pub fn decode(frame: &[u8]) -> Result<(u8, Message)> {
    if frame.len() < HEADER + TRAILER || frame[..2] != MAGIC {
        return Err(InvalidArgument("not a console frame"));
    }
    let len = u16::from_le_bytes([frame[5], frame[6]]) as usize;
    if frame.len() != HEADER + len + TRAILER {
        return Err(InvalidArgument("frame length does not match its header"));
    }
    let crc = u16::from_le_bytes([frame[frame.len() - 2], frame[frame.len() - 1]]);
    if zhiyun::crc16(&frame[2..frame.len() - 2]) != crc {
        return Err(InvalidArgument("CRC mismatch"));
    }
    if frame[2] != VERSION {
        return Err(InvalidArgument("unsupported protocol version"));
    }
    let (kind, seq) = (frame[3], frame[4]);
    let mut r = Reader(&frame[HEADER..HEADER + len]);
    let message = match kind {
        TYPE_HELLO => {
            let role = match r.u8()? {
                0 => Role::Phone,
                1 => Role::Console,
                _ => return Err(InvalidArgument("unknown role")),
            };
            Message::Hello { role, name: r.text()? }
        }
        TYPE_LIST_DEVICES => Message::ListDevices,
        TYPE_DEVICE_LIST => {
            let count = r.u8()?;
            let mut devices = Vec::with_capacity(count as usize);
            for _ in 0..count {
                let handle = r.u16()?;
                let capabilities = r.u8()?;
                let min_kelvin = r.u16()?;
                let max_kelvin = r.u16()?;
                devices.push(DeviceInfo { handle, name: r.text()?, capabilities, min_kelvin, max_kelvin });
            }
            Message::DeviceList(devices)
        }
        TYPE_STATE => Message::State(DeviceState {
            handle: r.u16()?,
            connection: match r.u8()? {
                0 => Connection::Disconnected,
                1 => Connection::Connecting,
                2 => Connection::Connected,
                3 => Connection::Failed,
                _ => return Err(InvalidArgument("unknown connection state")),
            },
            power: match r.u8()? {
                NO_U8 => None,
                v => Some(v != 0),
            },
            brightness: some_u16(r.u16()?),
            kelvin: some_u16(r.u16()?),
            hue: some_u16(r.u16()?),
            saturation: Some(r.u8()?).filter(|&v| v != NO_U8),
            mode: match r.u8()? {
                0 => Some(Mode::Cct),
                1 => Some(Mode::Hsi),
                2 => Some(Mode::Effects),
                NO_U8 => None,
                _ => return Err(InvalidArgument("unknown mode")),
            },
            effect: effect_from(r.u8()?)?,
        }),
        TYPE_SET => {
            let handle = r.u16()?;
            let mask = r.u8()?;
            let has = |bit: u8| mask & (1 << bit) != 0;
            let (power, brightness, kelvin, hue, saturation, effect) = (r.u8()?, r.u16()?, r.u16()?, r.u16()?, r.u8()?, r.u8()?);
            Message::Set(SetCommand {
                handle,
                power: has(0).then_some(power != 0),
                brightness: has(1).then_some(brightness),
                kelvin: has(2).then_some(kelvin),
                hue: has(3).then_some(hue),
                saturation: has(4).then_some(saturation),
                effect: if has(5) { effect_from(effect)? } else { None },
            })
        }
        TYPE_ACK => Message::Ack {
            of_seq: r.u8()?,
            status: match r.u8()? {
                0 => AckStatus::Ok,
                1 => AckStatus::UnknownDevice,
                2 => AckStatus::NotConnected,
                3 => AckStatus::Unsupported,
                4 => AckStatus::Failed,
                _ => return Err(InvalidArgument("unknown ack status")),
            },
        },
        _ => return Err(InvalidArgument("unknown message type")),
    };
    r.end()?;
    Ok((seq, message))
}

/// Reassembles a byte stream: returns (bytes to keep for the next call, complete frames).
/// Garbage and frames with a bad CRC are skipped by resyncing on the next magic.
pub fn split_frames(remainder: &[u8], chunk: &[u8]) -> (Vec<u8>, Vec<Vec<u8>>) {
    let mut bytes = remainder.to_vec();
    bytes.extend_from_slice(chunk);
    let mut frames = Vec::new();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] != MAGIC[0] {
            i += 1;
            continue;
        }
        if i + 1 >= bytes.len() {
            break;
        }
        if bytes[i + 1] != MAGIC[1] {
            i += 1;
            continue;
        }
        if bytes.len() - i < HEADER {
            break;
        }
        let len = u16::from_le_bytes([bytes[i + 5], bytes[i + 6]]) as usize;
        if len > MAX_PAYLOAD {
            i += 1;
            continue;
        }
        let end = i + HEADER + len + TRAILER;
        if bytes.len() < end {
            break;
        }
        let crc = u16::from_le_bytes([bytes[end - 2], bytes[end - 1]]);
        if zhiyun::crc16(&bytes[i + 2..end - 2]) != crc {
            i += 1;
            continue;
        }
        frames.push(bytes[i..end].to_vec());
        i = end;
    }
    (bytes[i.min(bytes.len())..].to_vec(), frames)
}

#[cfg(test)]
mod tests {
    use super::*;
    use alloc::string::ToString;
    use alloc::vec;

    fn samples() -> Vec<Message> {
        vec![
            Message::Hello { role: Role::Console, name: "小灯控台".to_string() },
            Message::ListDevices,
            Message::DeviceList(vec![
                DeviceInfo { handle: 1, name: "影器 GC30".to_string(), capabilities: CAP_BRIGHTNESS | CAP_CCT | CAP_EFFECTS, min_kelvin: 2700, max_kelvin: 6500 },
                DeviceInfo { handle: 2, name: "南光 豌豆".to_string(), capabilities: 0b10_1111, min_kelvin: 2700, max_kelvin: 7500 },
            ]),
            Message::DeviceList(vec![]),
            Message::State(DeviceState {
                handle: 1,
                connection: Connection::Connected,
                power: Some(true),
                brightness: Some(500),
                kelvin: Some(5600),
                hue: None,
                saturation: None,
                mode: Some(Mode::Cct),
                effect: None,
            }),
            Message::State(DeviceState {
                handle: 2,
                connection: Connection::Failed,
                power: None,
                brightness: None,
                kelvin: None,
                hue: Some(300),
                saturation: Some(80),
                mode: Some(Mode::Effects),
                effect: Some(EffectType::GcM24),
            }),
            Message::Set(SetCommand { handle: 1, brightness: Some(1000), ..Default::default() }),
            Message::Set(SetCommand {
                handle: 3,
                power: Some(false),
                brightness: Some(0),
                kelvin: Some(3200),
                hue: Some(0),
                saturation: Some(0),
                effect: Some(EffectType::Flash),
            }),
            Message::Ack { of_seq: 7, status: AckStatus::NotConnected },
        ]
    }

    #[test]
    fn crc_is_xmodem() {
        assert_eq!(zhiyun::crc16(b"123456789"), 0x31C3);
    }

    #[test]
    fn every_message_round_trips() {
        for (seq, m) in samples().into_iter().enumerate() {
            let frame = encode(seq as u8, &m).unwrap();
            assert_eq!(decode(&frame).unwrap(), (seq as u8, m));
        }
    }

    #[test]
    fn set_frame_is_pinned() {
        let frame = encode(9, &Message::Set(SetCommand { handle: 1, brightness: Some(500), ..Default::default() })).unwrap();
        // header | handle 0001 | mask 02 | power 00 | bri 01F4 | kelvin 0000 | hue 0000 | sat 00 | effect 00 | crc
        assert_eq!(crate::hex(&frame[..HEADER]), "4c480105090c00");
        assert_eq!(crate::hex(&frame[HEADER..frame.len() - 2]), "01000200f401000000000000");
        assert_eq!(frame.len(), HEADER + 12 + TRAILER);
    }

    #[test]
    fn stream_survives_splits_garbage_and_corruption() {
        let frames: Vec<Vec<u8>> = samples().iter().enumerate().map(|(i, m)| encode(i as u8, m).unwrap()).collect();
        let mut corrupt = frames[0].clone();
        corrupt[8] ^= 0xFF;
        let mut stream = vec![0x00, b'L', 0x11, b'L'];
        stream.extend_from_slice(&corrupt);
        for f in &frames {
            stream.extend_from_slice(f);
        }
        stream.extend_from_slice(&frames[1][..4]);

        for cut in [0, 1, 5, 9, stream.len() / 2, stream.len()] {
            let (rest, mut got) = split_frames(&[], &stream[..cut]);
            let (rest, more) = split_frames(&rest, &stream[cut..]);
            got.extend(more);
            assert_eq!(got, frames, "cut at {cut}");
            assert_eq!(rest, frames[1][..4].to_vec(), "cut at {cut}");
        }
    }

    #[test]
    fn bad_frames_are_errors_not_panics() {
        let good = encode(1, &Message::Ack { of_seq: 1, status: AckStatus::Ok }).unwrap();
        assert!(decode(&good[..good.len() - 1]).is_err());
        let mut bad_type = good.clone();
        bad_type[3] = 0x7F;
        let crc = zhiyun::crc16(&bad_type[2..bad_type.len() - 2]).to_le_bytes();
        let n = bad_type.len();
        bad_type[n - 2..].copy_from_slice(&crc);
        assert!(decode(&bad_type).is_err());
        assert!(encode(0, &Message::Hello { role: Role::Phone, name: "x".repeat(256) }).is_err());
    }
}
