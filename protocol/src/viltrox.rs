//! Viltrox lights, SIG Mesh vendor opcode `company<<8 | 0xC0` (factory company 0x0002).
//! Payload `(on?0x80:0)|brightness, tint+100, K/100, 00`; direct GATT (NUS) writes the same 4 bytes.

pub const COMPANY: u16 = 0x0002;
pub const OPCODE_BYTE: u8 = 0xC0;
pub const SEND_OPCODE: u32 = 0x0002C0;

pub fn control(on: bool, brightness_percent: i32, kelvin: i32, tint: i32) -> [u8; 4] {
    let head = (if on { 0x80 } else { 0 }) | brightness_percent.clamp(0, 100);
    [head as u8, (tint.clamp(-100, 100) + 100) as u8, (kelvin.clamp(2500, 8500) / 100) as u8, 0]
}
