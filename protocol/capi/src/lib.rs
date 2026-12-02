//! C interface to the console protocol (`include/lighthub_console.h`), for the ESP32-S3 console firmware.
//! The structs below mirror the header field for field; keep both in step.

use lighthub_protocol::console::{self, DeviceInfo, Message, Role, SetCommand};
use lighthub_protocol::effect::EffectType;
use std::collections::VecDeque;
use std::ffi::{c_char, c_int, CStr};

pub const LH_ERR_INVALID: i32 = -1;
pub const LH_ERR_TOO_SMALL: i32 = -2;

#[repr(C)]
#[derive(Debug, Clone, Copy, Default)]
pub struct LhSet {
    pub handle: u16,
    pub mask: u8,
    pub power: u8,
    pub brightness: u16,
    pub kelvin: u16,
    pub hue: u16,
    pub saturation: u8,
    pub effect: u8,
}

#[repr(C)]
#[derive(Debug, Clone, Copy)]
pub struct LhDevice {
    pub handle: u16,
    pub capabilities: u8,
    pub min_kelvin: u16,
    pub max_kelvin: u16,
    pub name: [c_char; 256],
}

#[repr(C)]
#[derive(Debug, Clone, Copy)]
pub struct LhMessage {
    pub r#type: u8,
    pub seq: u8,
    pub role: u8,
    pub name: [c_char; 256],
    pub device_count: u8,
    pub handle: u16,
    pub connection: u8,
    pub power: u8,
    pub brightness: u16,
    pub kelvin: u16,
    pub hue: u16,
    pub saturation: u8,
    pub mode: u8,
    pub effect: u8,
    pub ack_seq: u8,
    pub ack_status: u8,
}

impl LhMessage {
    fn empty() -> Self {
        Self {
            r#type: 0,
            seq: 0,
            role: 0,
            name: [0; 256],
            device_count: 0,
            handle: 0,
            connection: 0,
            power: 0,
            brightness: 0,
            kelvin: 0,
            hue: 0,
            saturation: 0,
            mode: 0,
            effect: 0,
            ack_seq: 0,
            ack_status: 0,
        }
    }
}

/// Copies `text` NUL-terminated into `out`, cut to 255 bytes (protocol texts never exceed that).
fn copy_text(text: &str, out: &mut [c_char; 256]) {
    let bytes = &text.as_bytes()[..text.len().min(255)];
    for (o, &b) in out.iter_mut().zip(bytes) {
        *o = b as c_char;
    }
    out[bytes.len()] = 0;
}

fn effect_code(e: Option<EffectType>) -> u8 {
    e.map_or(0, |e| e as u8 + 1)
}

/// Writes `frame` into the caller's buffer.
unsafe fn write_frame(frame: lighthub_protocol::Result<Vec<u8>>, out: *mut u8, out_len: usize) -> i32 {
    let Ok(frame) = frame else { return LH_ERR_INVALID };
    if out.is_null() {
        return LH_ERR_INVALID;
    }
    if frame.len() > out_len {
        return LH_ERR_TOO_SMALL;
    }
    std::ptr::copy_nonoverlapping(frame.as_ptr(), out, frame.len());
    frame.len() as i32
}

/// # Safety
/// `name` must be a NUL-terminated string and `out` must point to `out_len` writable bytes.
#[no_mangle]
pub unsafe extern "C" fn lh_console_encode_hello(seq: u8, name: *const c_char, out: *mut u8, out_len: usize) -> i32 {
    if name.is_null() {
        return LH_ERR_INVALID;
    }
    let Ok(name) = CStr::from_ptr(name).to_str() else { return LH_ERR_INVALID };
    write_frame(console::encode(seq, &Message::Hello { role: Role::Console, name: name.to_string() }), out, out_len)
}

/// # Safety
/// `out` must point to `out_len` writable bytes.
#[no_mangle]
pub unsafe extern "C" fn lh_console_encode_list_devices(seq: u8, out: *mut u8, out_len: usize) -> i32 {
    write_frame(console::encode(seq, &Message::ListDevices), out, out_len)
}

/// # Safety
/// `cmd` must point to a valid `lh_set_t` and `out` to `out_len` writable bytes.
#[no_mangle]
pub unsafe extern "C" fn lh_console_encode_set(seq: u8, cmd: *const LhSet, out: *mut u8, out_len: usize) -> i32 {
    let Some(c) = cmd.as_ref() else { return LH_ERR_INVALID };
    let has = |bit: u8| c.mask & bit != 0;
    let effect = if has(1 << 5) {
        match c.effect {
            0 => None,
            code => match EffectType::ALL.get(code as usize - 1) {
                Some(&e) => Some(e),
                None => return LH_ERR_INVALID,
            },
        }
    } else {
        None
    };
    let command = SetCommand {
        handle: c.handle,
        power: has(1 << 0).then_some(c.power != 0),
        brightness: has(1 << 1).then_some(c.brightness),
        kelvin: has(1 << 2).then_some(c.kelvin),
        hue: has(1 << 3).then_some(c.hue),
        saturation: has(1 << 4).then_some(c.saturation),
        effect,
    };
    write_frame(console::encode(seq, &Message::Set(command)), out, out_len)
}

/// Reassembles and decodes frames from the phone.
pub struct LhConsoleReader {
    rest: Vec<u8>,
    frames: VecDeque<Vec<u8>>,
    devices: Vec<DeviceInfo>,
}

#[no_mangle]
pub extern "C" fn lh_console_reader_new() -> *mut LhConsoleReader {
    Box::into_raw(Box::new(LhConsoleReader { rest: Vec::new(), frames: VecDeque::new(), devices: Vec::new() }))
}

/// # Safety
/// `reader` must come from `lh_console_reader_new` and not be used afterwards.
#[no_mangle]
pub unsafe extern "C" fn lh_console_reader_free(reader: *mut LhConsoleReader) {
    if !reader.is_null() {
        drop(Box::from_raw(reader));
    }
}

/// # Safety
/// `reader` must be live and `data` must point to `len` readable bytes.
#[no_mangle]
pub unsafe extern "C" fn lh_console_reader_push(reader: *mut LhConsoleReader, data: *const u8, len: usize) {
    let Some(r) = reader.as_mut() else { return };
    if data.is_null() || len == 0 {
        return;
    }
    let (rest, frames) = console::split_frames(&r.rest, std::slice::from_raw_parts(data, len));
    r.rest = rest;
    r.frames.extend(frames);
}

/// # Safety
/// `reader` must be live and `msg` must point to a writable `lh_message_t`.
#[no_mangle]
pub unsafe extern "C" fn lh_console_reader_next(reader: *mut LhConsoleReader, msg: *mut LhMessage) -> c_int {
    let (Some(r), Some(out)) = (reader.as_mut(), msg.as_mut()) else { return 0 };
    while let Some(frame) = r.frames.pop_front() {
        // Frames this side cannot decode (other version, unknown type) are skipped, per the spec.
        let Ok((seq, message)) = console::decode(&frame) else { continue };
        let mut m = LhMessage::empty();
        m.seq = seq;
        match message {
            Message::Hello { role, name } => {
                m.r#type = console::TYPE_HELLO;
                m.role = role as u8;
                copy_text(&name, &mut m.name);
            }
            Message::ListDevices => m.r#type = console::TYPE_LIST_DEVICES,
            Message::DeviceList(devices) => {
                m.r#type = console::TYPE_DEVICE_LIST;
                m.device_count = devices.len() as u8;
                r.devices = devices;
            }
            Message::State(s) => {
                m.r#type = console::TYPE_STATE;
                m.handle = s.handle;
                m.connection = s.connection as u8;
                m.power = s.power.map_or(0xFF, u8::from);
                m.brightness = s.brightness.unwrap_or(0xFFFF);
                m.kelvin = s.kelvin.unwrap_or(0xFFFF);
                m.hue = s.hue.unwrap_or(0xFFFF);
                m.saturation = s.saturation.unwrap_or(0xFF);
                m.mode = s.mode.map_or(0xFF, |v| v as u8);
                m.effect = effect_code(s.effect);
            }
            Message::Set(c) => {
                // The console does not normally receive Set; reported with its handle only.
                m.r#type = console::TYPE_SET;
                m.handle = c.handle;
            }
            Message::Ack { of_seq, status } => {
                m.r#type = console::TYPE_ACK;
                m.ack_seq = of_seq;
                m.ack_status = status as u8;
            }
        }
        *out = m;
        return 1;
    }
    0
}

/// # Safety
/// `reader` must be live and `out` must point to a writable `lh_device_t`.
#[no_mangle]
pub unsafe extern "C" fn lh_console_reader_device(reader: *const LhConsoleReader, index: u8, out: *mut LhDevice) -> c_int {
    let (Some(r), Some(out)) = (reader.as_ref(), out.as_mut()) else { return 0 };
    let Some(d) = r.devices.get(index as usize) else { return 0 };
    out.handle = d.handle;
    out.capabilities = d.capabilities;
    out.min_kelvin = d.min_kelvin;
    out.max_kelvin = d.max_kelvin;
    copy_text(&d.name, &mut out.name);
    1
}

#[cfg(test)]
mod tests {
    use super::*;
    use lighthub_protocol::console::{AckStatus, Connection, DeviceState};

    fn name(buf: &[c_char; 256]) -> String {
        unsafe { CStr::from_ptr(buf.as_ptr()) }.to_str().unwrap().to_string()
    }

    #[test]
    fn set_encodes_like_the_core() {
        let cmd = LhSet { handle: 1, mask: 1 << 1 | 1 << 5, brightness: 500, effect: 1, ..Default::default() };
        let mut buf = [0u8; LH_CONSOLE_MAX_FRAME];
        let n = unsafe { lh_console_encode_set(9, &cmd, buf.as_mut_ptr(), buf.len()) };
        let expected = console::encode(
            9,
            &Message::Set(SetCommand { handle: 1, brightness: Some(500), effect: Some(EffectType::Flash), ..Default::default() }),
        )
        .unwrap();
        assert_eq!(&buf[..n as usize], expected.as_slice());
        assert_eq!(unsafe { lh_console_encode_set(9, &cmd, buf.as_mut_ptr(), 5) }, LH_ERR_TOO_SMALL);
        let bad = LhSet { mask: 1 << 5, effect: 200, ..Default::default() };
        assert_eq!(unsafe { lh_console_encode_set(9, &bad, buf.as_mut_ptr(), buf.len()) }, LH_ERR_INVALID);
    }

    #[test]
    fn reader_decodes_a_split_stream() {
        let list = console::encode(
            1,
            &Message::DeviceList(vec![DeviceInfo { handle: 7, name: "影器 GC30".into(), capabilities: 0b100011, min_kelvin: 2700, max_kelvin: 6500 }]),
        )
        .unwrap();
        let state = console::encode(
            2,
            &Message::State(DeviceState {
                handle: 7,
                connection: Connection::Connected,
                power: Some(true),
                brightness: Some(400),
                kelvin: None,
                hue: None,
                saturation: None,
                mode: None,
                effect: None,
            }),
        )
        .unwrap();
        let ack = console::encode(3, &Message::Ack { of_seq: 9, status: AckStatus::Ok }).unwrap();
        let stream = [list, state, ack].concat();

        unsafe {
            let r = lh_console_reader_new();
            lh_console_reader_push(r, stream.as_ptr(), 5);
            let mut m = LhMessage::empty();
            assert_eq!(lh_console_reader_next(r, &mut m), 0);
            lh_console_reader_push(r, stream[5..].as_ptr(), stream.len() - 5);

            assert_eq!(lh_console_reader_next(r, &mut m), 1);
            assert_eq!((m.r#type, m.device_count), (console::TYPE_DEVICE_LIST, 1));
            let mut d: LhDevice = std::mem::zeroed();
            assert_eq!(lh_console_reader_device(r, 0, &mut d), 1);
            assert_eq!((d.handle, name(&d.name).as_str()), (7, "影器 GC30"));
            assert_eq!(lh_console_reader_device(r, 1, &mut d), 0);

            assert_eq!(lh_console_reader_next(r, &mut m), 1);
            assert_eq!((m.r#type, m.handle, m.brightness, m.kelvin), (console::TYPE_STATE, 7, 400, 0xFFFF));

            assert_eq!(lh_console_reader_next(r, &mut m), 1);
            assert_eq!((m.r#type, m.ack_seq, m.ack_status), (console::TYPE_ACK, 9, 0));
            assert_eq!(lh_console_reader_next(r, &mut m), 0);
            lh_console_reader_free(r);
        }
    }

    const LH_CONSOLE_MAX_FRAME: usize = 1033;
}
