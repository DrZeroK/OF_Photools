//! Godox continuous lights, SIG Mesh vendor frames (opcode 0x0211F0, company 0x0211).
//!
//! 8 bytes: `cmd + 6 data bytes + CRC-8/MAXIM` (poly 0x8C, reflected).
//! - CCT 0xF0: `bri, K/100, (tint+50), 00, tint, decimal`
//! - HSI 0xF1: `bri, hue&0xFF, hue>>8, sat, 00, decimal`
//! - power 0xFE: `on?00:01, FF FF FF FF FF` (the official app sends each frame twice)

pub const SEND_OPCODE: u32 = 0x0211F0;
pub const RESPONSE_OPCODE: u32 = 0x0211F1;
pub const CMD_CCT: i32 = 0xF0;
pub const CMD_HSI: i32 = 0xF1;
pub const CMD_POWER: i32 = 0xFE;

const TABLE: [u8; 256] = {
    let mut t = [0u8; 256];
    let mut i = 0;
    while i < 256 {
        let mut c = i as u8;
        let mut j = 0;
        while j < 8 {
            c = if c & 1 != 0 { (c >> 1) ^ 0x8C } else { c >> 1 };
            j += 1;
        }
        t[i] = c;
        i += 1;
    }
    t
};

pub fn crc8(data: &[u8]) -> u8 {
    data.iter().fold(0u8, |crc, &b| TABLE[(crc ^ b) as usize])
}

fn frame(data: [i32; 7]) -> [u8; 8] {
    let mut out = [0u8; 8];
    for (o, d) in out.iter_mut().zip(data) {
        *o = d as u8;
    }
    out[7] = crc8(&out[..7]);
    out
}

/// 0 = on, 1 = off.
pub fn power(on: bool) -> [u8; 8] {
    frame([CMD_POWER, if on { 0 } else { 1 }, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF])
}

/// `brightness` 0..100, `decimal` 0..9, `kelvin` in steps of 100, `tint` −100..100.
pub fn cct(brightness: i32, decimal: i32, kelvin: i32, tint: i32) -> [u8; 8] {
    frame([CMD_CCT, brightness, kelvin / 100, tint + 50, 0, tint, decimal])
}

/// `hue` 0..359, `saturation` 0..100.
pub fn hsi(brightness: i32, decimal: i32, hue: i32, saturation: i32) -> [u8; 8] {
    frame([CMD_HSI, brightness, hue & 0xFF, ((hue as u32 >> 8) & 0xFF) as i32, saturation, 0, decimal])
}

/// 0..1000 brightness → (whole percent, 0.1 % digit).
pub fn brightness_pair(brightness: i32, fractional: bool) -> (i32, i32) {
    let tenths = if fractional { brightness } else { (brightness / 10) * 10 };
    (tenths / 10, tenths % 10)
}

/// A Godox model (Kotlin `GodoxProduct`). Source: Multi-brand light link 1.0.20 `godox-protocol.js`
/// products table, matching the Godox Light 4.2.3 model enum. `radio_id` is the 2-byte product code a
/// light advertises before provisioning; after provisioning its advertising name is `model`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Product {
    pub radio_id: &'static str,
    pub model: &'static str,
    pub min_kelvin: i32,
    pub max_kelvin: i32,
    pub min_tint: i32,
    pub max_tint: i32,
    pub supports_cct: bool,
    pub supports_color: bool,
    /// Brightness has a 0.1 % digit (byte 7 of the frame).
    pub fractional_brightness: bool,
}

impl Product {
    pub fn supports_tint(&self) -> bool {
        self.min_tint < self.max_tint
    }

    pub fn supports_brightness_only(&self) -> bool {
        !self.supports_cct && !self.supports_color
    }
}

const fn product(
    radio_id: &'static str,
    model: &'static str,
    k: (i32, i32),
    tint: (i32, i32),
    supports_cct: bool,
    supports_color: bool,
    fractional_brightness: bool,
) -> Product {
    Product {
        radio_id,
        model,
        min_kelvin: k.0,
        max_kelvin: k.1,
        min_tint: tint.0,
        max_tint: tint.1,
        supports_cct,
        supports_color,
        fractional_brightness,
    }
}

pub const PRODUCTS: [Product; 218] = [
    product("0001", "TL60", (2700, 6500), (0, 0), true, true, false),
    product("0002", "TL30", (2700, 6500), (-50, 50), true, true, false),
    product("0003", "SZ150R", (2800, 6500), (-50, 50), true, true, false),
    product("0004", "LD75R", (2500, 8500), (-50, 50), true, true, false),
    product("0005", "LD150R", (2500, 8500), (-50, 50), true, true, false),
    product("0006", "LD150RS", (2500, 8500), (-50, 50), true, true, false),
    product("0007", "CL10", (0, 0), (0, 0), false, true, false),
    product("0008", "SZ200Bi", (2800, 6500), (0, 0), true, false, false),
    product("0009", "ES45", (2800, 6500), (0, 0), true, false, false),
    product("000A", "M600D", (5600, 5600), (0, 0), true, false, true),
    product("000B", "UL60", (5600, 5600), (0, 0), true, false, false),
    product("000C", "WL4B", (5600, 5600), (0, 0), true, false, false),
    product("000D", "S60", (5600, 5600), (0, 0), true, false, false),
    product("000E", "SL100D", (5600, 5600), (0, 0), true, false, false),
    product("000F", "SL100Bi", (2800, 6500), (0, 0), true, false, false),
    product("0010", "ML60Bi", (2800, 6500), (0, 0), true, false, false),
    product("0011", "WL8P", (2700, 8500), (0, 0), true, false, false),
    product("0012", "ML30Bi", (2800, 6500), (0, 0), true, false, false),
    product("0013", "ML30", (5600, 5600), (0, 0), true, false, false),
    product("0014", "M300D", (5600, 5600), (0, 0), true, false, false),
    product("0015", "S60Bi", (2800, 6500), (0, 0), true, false, false),
    product("0016", "UL60Bi", (2800, 6500), (0, 0), true, false, false),
    product("0017", "C5R", (2500, 8500), (0, 0), true, true, false),
    product("0018", "TL120", (2700, 6500), (0, 0), true, true, false),
    product("0019", "TL180", (2700, 6500), (0, 0), true, true, false),
    product("001A", "M200D", (5600, 5600), (0, 0), true, false, false),
    product("001B", "UL150II", (5600, 5600), (0, 0), true, false, false),
    product("001C", "M200Bi", (2800, 6500), (0, 0), true, false, false),
    product("001D", "UL150IIBI", (2800, 6500), (0, 0), true, false, false),
    product("001E", "M300Bi", (2800, 6500), (0, 0), true, false, false),
    product("001F", "ES30", (2800, 6500), (0, 0), true, false, false),
    product("0020", "M600Bi", (2800, 6500), (0, 0), true, false, true),
    product("0021", "LA150D", (5600, 5600), (0, 0), true, false, false),
    product("0022", "LA150Bi", (2800, 6500), (0, 0), true, false, false),
    product("0023", "LA200D", (5600, 5600), (0, 0), true, false, false),
    product("0024", "LA200Bi", (2800, 6500), (0, 0), true, false, false),
    product("0025", "RF1", (2700, 6500), (0, 0), false, false, false),
    product("0026", "LED6R", (3200, 6500), (0, 0), true, false, false),
    product("0027", "LED6Bi", (3200, 6500), (0, 0), true, false, false),
    product("002A", "TP2R", (2000, 10000), (-50, 50), true, true, false),
    product("002B", "TP4R", (2000, 10000), (-50, 50), true, true, false),
    product("002C", "G1200D", (5600, 5600), (0, 0), true, false, true),
    product("002D", "M400R", (1800, 10000), (-50, 50), true, true, false),
    product("002E", "WT40D", (5600, 5600), (0, 0), true, false, false),
    product("002F", "WT40R", (1800, 10000), (-50, 50), true, true, false),
    product("0030", "WT25R", (1800, 10000), (-50, 50), true, true, false),
    product("0031", "WT25D", (5600, 5600), (0, 0), true, false, false),
    product("0032", "WT60R", (1800, 10000), (-50, 50), true, true, false),
    product("0033", "WT60D", (5600, 5600), (0, 0), true, false, false),
    product("0034", "SL300II", (5600, 5600), (0, 0), true, false, false),
    product("0035", "SL300IIBi", (2800, 6500), (0, 0), true, false, false),
    product("0036", "VL300II", (5600, 5600), (0, 0), true, false, false),
    product("0037", "VL200II", (5600, 5600), (0, 0), true, false, false),
    product("0038", "VL150II", (5600, 5600), (0, 0), true, false, false),
    product("0039", "SL60IID", (5600, 5600), (0, 0), true, false, false),
    product("003A", "SL60IIBi", (2800, 6500), (0, 0), true, false, false),
    product("003B", "SL150III", (5600, 5600), (0, 0), true, false, false),
    product("003C", "SL200III", (5600, 5600), (0, 0), true, false, false),
    product("003D", "SL300III", (5600, 5600), (0, 0), true, false, false),
    product("003E", "SL150IIIbi", (2800, 6500), (0, 0), true, false, false),
    product("003F", "SL200IIIBi", (2800, 6500), (0, 0), true, false, false),
    product("0040", "SL300IIIbi", (2800, 6500), (0, 0), true, false, false),
    product("0041", "LDX50Bi", (2800, 6500), (0, 0), true, false, false),
    product("0042", "LDX100Bi", (2800, 6500), (0, 0), true, false, false),
    product("0043", "LDX50R", (2500, 10000), (-50, 50), true, true, false),
    product("0044", "LDX100R", (2500, 10000), (-50, 50), true, true, false),
    product("0045", "TP8R", (2000, 10000), (-50, 50), true, true, false),
    product("0046", "C7R", (2000, 10000), (-50, 50), true, true, false),
    product("0047", "C10R", (2000, 10000), (-50, 50), true, true, false),
    product("0048", "FH50Bi", (2800, 6500), (0, 0), true, false, false),
    product("0049", "FH50R", (2500, 10000), (-50, 50), true, true, false),
    product("004A", "SZ300R", (2500, 10000), (-50, 50), true, true, false),
    product("004B", "MG1200Bi", (2800, 6500), (0, 0), true, false, true),
    product("004D", "P300R", (1800, 10000), (-100, 100), true, true, true),
    product("004E", "P600R", (1800, 10000), (-100, 100), true, true, true),
    product("004F", "P2400R", (2800, 5600), (0, 0), true, true, true),
    product("0050", "MG800R", (2800, 5600), (0, 0), true, true, true),
    product("0053", "F200Bi", (2700, 8500), (0, 0), true, false, false),
    product("0054", "F400Bi", (2700, 8500), (0, 0), true, false, false),
    product("0055", "F600Bi", (2700, 8500), (0, 0), true, false, true),
    product("0056", "P600Bi Hard", (2800, 6500), (0, 0), true, false, true),
    product("0057", "AT200Bi", (2700, 8500), (0, 0), true, false, false),
    product("0058", "TPC2R", (2000, 10000), (-50, 50), true, true, false),
    product("0059", "TPC4R", (2000, 10000), (-50, 50), true, true, false),
    product("005A", "TPC8R", (2000, 10000), (-50, 50), true, true, false),
    product("005B", "P200Bi", (3200, 5600), (0, 0), true, false, false),
    product("005C", "SL150R", (2500, 10000), (-50, 50), true, true, false),
    product("005D", "SL300R", (2500, 10000), (-50, 50), true, true, false),
    product("005E", "LC500 mini", (2500, 8500), (0, 0), true, false, false),
    product("005F", "LC500R mini", (2500, 8500), (0, 0), true, true, false),
    product("0060", "M600R", (1800, 10000), (-100, 100), true, true, true),
    product("0061", "F7-120Bi", (3200, 5600), (0, 0), true, false, false),
    product("0062", "F7-120D", (5600, 5600), (0, 0), true, false, false),
    product("0063", "LC1000", (2500, 8500), (0, 0), true, false, false),
    product("0064", "LC1000R", (2500, 8500), (-50, 50), true, true, false),
    product("0065", "ML60IIBi", (2800, 6500), (0, 0), true, false, false),
    product("0066", "ML100Bi", (2800, 6500), (0, 0), true, false, false),
    product("0067", "M1000Bi", (2800, 6500), (0, 0), true, false, true),
    product("0068", "MG2400Bi", (2800, 6500), (0, 0), true, false, true),
    product("0069", "P600R Hard", (1800, 10000), (-100, 100), true, true, true),
    product("004C", "FFFF弃用", (2700, 6500), (0, 0), false, false, false),
    product("006A", "FR200Bi", (2500, 8500), (0, 0), true, false, false),
    product("006B", "P120Bi", (3200, 5600), (0, 0), true, false, false),
    product("006C", "P120D", (5600, 5600), (0, 0), true, false, false),
    product("006D", "P1200R Hard", (1800, 10000), (-100, 100), true, true, true),
    product("006E", "FR150Bi", (2500, 8500), (0, 0), true, false, false),
    product("006F", "DL150D", (5600, 5600), (0, 0), true, false, false),
    product("0070", "DL150Bi", (2800, 6500), (0, 0), true, false, false),
    product("0071", "DL200D", (5600, 5600), (0, 0), true, false, false),
    product("0072", "DL200Bi", (2800, 6500), (0, 0), true, false, false),
    product("0073", "MG1200R", (1800, 10000), (-100, 100), true, true, true),
    product("0074", "LA300R", (1800, 10000), (-100, 100), true, true, false),
    product("0075", "LA150R", (1800, 10000), (-100, 100), true, true, false),
    product("0076", "P260CPro", (2800, 6500), (0, 0), true, false, false),
    product("0077", "F800R", (1800, 10000), (-100, 100), true, true, true),
    product("0078", "MS60R", (1800, 10000), (-100, 100), true, true, true),
    product("0079", "LA300Bi", (2800, 6500), (0, 0), true, false, false),
    product("007A", "LP400Bi", (2800, 6500), (0, 0), true, false, false),
    product("007B", "LP600Bi", (2800, 6500), (0, 0), true, false, false),
    product("007C", "LP1200Bi", (2800, 6500), (0, 0), true, false, false),
    product("007D", "LP400R", (1800, 10000), (-50, 50), true, true, false),
    product("007E", "LP600R", (1800, 10000), (-50, 50), true, true, false),
    product("007F", "LP1200R", (1800, 10000), (-50, 50), true, true, false),
    product("0080", "M600Bi Pro", (2800, 6500), (0, 0), true, false, true),
    product("0081", "F400R", (1800, 10000), (-100, 100), true, true, true),
    product("0082", "F200R", (1800, 10000), (-100, 100), true, true, true),
    product("0083", "F100R", (1800, 10000), (-100, 100), true, true, true),
    product("0084", "MS60Bi", (2800, 6500), (0, 0), true, false, true),
    product("0085", "LA200R", (1800, 10000), (-100, 100), true, true, false),
    product("0086", "F200SR", (1800, 10000), (-100, 100), true, true, true),
    product("0088", "MG2400R", (1800, 10000), (-100, 100), true, true, true),
    product("0089", "MA5R", (1800, 10000), (-50, 50), true, true, false),
    product("008A", "RS60R", (1800, 10000), (-100, 100), true, true, true),
    product("008B", "RS60Bi", (2800, 6500), (0, 0), true, false, true),
    product("008C", "M300R", (1800, 10000), (-100, 100), true, true, true),
    product("008D", "P1200R Hard Pro", (1800, 10000), (-100, 100), true, true, true),
    product("008E", "ML60R", (1800, 10000), (-100, 100), true, true, false),
    product("008F", "ML100R", (1800, 10000), (-100, 100), true, true, false),
    product("0090", "ML150 RF", (1800, 10000), (-100, 100), true, true, false),
    product("0091", "MG4800R", (1800, 10000), (-100, 100), true, true, true),
    product("0092", "MG4800D", (5600, 5600), (-100, 100), true, false, true),
    product("0087", "M1000R", (1800, 10000), (-100, 100), true, true, true),
    product("0093", "MG2400Bi SE", (2800, 6500), (0, 0), true, false, true),
    product("0094", "LA600R", (1800, 10000), (-100, 100), true, true, false),
    product("0095", "LA600Bi", (2800, 6500), (0, 0), true, false, false),
    product("0096", "FL-D200", (1800, 10000), (-100, 100), true, true, true),
    product("0097", "ML80Bi", (2800, 6500), (0, 0), true, false, false),
    product("0098", "S60Bi-CB", (2800, 6500), (0, 0), true, false, true),
    product("0099", "P600R Hard Pro", (1800, 10000), (-100, 100), true, true, true),
    product("009A", "AM1600R", (1800, 10000), (-100, 100), true, true, true),
    product("009B", "LC500 Air", (2800, 6500), (0, 0), true, false, false),
    product("009C", "LC500R Air", (2800, 10000), (-100, 100), true, true, false),
    product("009D", "AT20 Battery", (2800, 6500), (0, 0), true, false, false),
    product("009E", "AT20C Battery", (1800, 10000), (-100, 100), true, true, false),
    product("009F", "FL15Bi", (2800, 6500), (0, 0), true, false, false),
    product("00A0", "MG6K", (2800, 10000), (-100, 100), true, false, true),
    product("00A1", "C30R", (1800, 10000), (-50, 50), true, true, false),
    product("00A2", "F7-300R", (1800, 10000), (-100, 100), true, true, true),
    product("00A3", "SL300R", (1800, 10000), (-100, 100), true, true, true),
    product("00A4", "ML100Bi(新版）", (2800, 6500), (0, 0), true, false, false),
    product("00A5", "ML150Bi", (2800, 6500), (0, 0), true, false, false),
    product("00A6", "ML40Bi", (2800, 6500), (0, 0), true, false, false),
    product("00A7", "ML40R", (1800, 10000), (-100, 100), true, true, false),
    product("00A8", "LP800Bi", (2800, 6500), (0, 0), true, false, false),
    product("00A9", "MA5R Plus", (1800, 10000), (-50, 50), true, true, false),
    product("00AA", "P1200R Hard P8", (1800, 10000), (-100, 100), true, true, true),
    product("00AB", "LR150 Air", (2800, 6500), (0, 0), true, false, false),
    product("00AC", "LR120 Air", (2800, 6500), (0, 0), true, false, false),
    product("00AD", "LE300Bi", (2800, 6500), (0, 0), true, false, false),
    product("00AE", "LE200Bi", (2800, 6500), (0, 0), true, false, false),
    product("00AF", "LE150Bi", (2800, 6500), (0, 0), true, false, false),
    product("00B0", "LA300D II", (5600, 5600), (0, 0), true, false, false),
    product("00B1", "LA200D II", (5600, 5600), (0, 0), true, false, false),
    product("00B2", "LA150D II", (5600, 5600), (0, 0), true, false, false),
    product("00B3", "RS100BI", (2800, 6500), (0, 0), true, false, true),
    product("00B4", "RS100R", (1800, 10000), (-100, 100), true, true, true),
    product("00B5", "SL300 RF", (1800, 10000), (-100, 100), true, true, true),
    product("00B6", "SL200 RF", (1800, 10000), (-100, 100), true, true, true),
    product("00B7", "SL150 RF", (1800, 10000), (-100, 100), true, true, true),
    product("00B8", "LE600Bi", (2800, 6500), (0, 0), true, false, false),
    product("00B9", "P600R Hard P4", (1800, 10000), (-100, 100), true, true, true),
    product("00BA", "LC500 Air Hard", (2800, 6500), (0, 0), true, false, false),
    product("00BB", "MG4K", (2800, 10000), (-100, 100), true, false, true),
    product("00BC", "OP120R", (1800, 10000), (-100, 100), true, true, true),
    product("00BD", "OP200R", (1800, 10000), (-100, 100), true, true, true),
    product("00BE", "DL625Bi", (2800, 6500), (0, 0), true, false, false),
    product("00BF", "DL330Bi", (2800, 6500), (0, 0), true, false, false),
    product("00C0", "DL200Bi", (2800, 6500), (0, 0), true, false, false),
    product("00C1", "PL600 RF", (1800, 10000), (-100, 100), true, true, true),
    product("00C2", "MG4KR", (1800, 10000), (-100, 100), true, true, true),
    product("00C3", "PL1200 RF", (1800, 10000), (-100, 100), true, true, true),
    product("00C4", "MS15R", (1800, 10000), (-100, 100), true, true, true),
    product("00C5", "LE300R", (1800, 10000), (-100, 100), true, true, false),
    product("00C6", "LE200R", (1800, 10000), (-100, 100), true, true, false),
    product("00C7", "LE600R", (1800, 10000), (-100, 100), true, true, false),
    product("00C8", "ParTrix", (1800, 10000), (-100, 100), true, true, true),
    product("0051", "RGB01", (2500, 8500), (0, 0), true, true, false),
    product("00CA", "LF40R", (2800, 6500), (0, 0), true, true, false),
    product("00CB", "UP-C300", (1800, 10000), (-100, 100), true, true, false),
    product("00CC", "OP120Bi", (2800, 6500), (0, 0), true, false, true),
    product("00CD", "OP200Bi", (2800, 6500), (0, 0), true, false, true),
    product("00CE", "UP-C150", (1800, 10000), (-100, 100), true, true, true),
    product("00CF", "LT1", (0, 0), (0, 0), false, false, false),
    product("00D0", "SL300Bi", (1800, 10000), (-100, 100), true, false, false),
    product("00D1", "SL200Bi", (1800, 10000), (-100, 100), true, false, false),
    product("00D2", "LE200D", (5600, 5600), (0, 0), true, false, false),
    product("00D3", "B5R", (1800, 10000), (-100, 100), true, true, true),
    product("00D4", "LF30BI", (2800, 6500), (0, 0), true, false, false),
    product("00D6", "FL200Bi 22K", (2800, 6500), (0, 0), true, false, false),
    product("00D7", "AM800R", (1800, 10000), (-100, 100), true, true, true),
    product("00D8", "LF20BI", (2800, 6500), (0, 0), true, false, false),
    product("00D9", "FL100BI", (2800, 6500), (0, 0), true, false, false),
    product("00DA", "MG6KR", (2500, 10000), (-100, 100), true, true, true),
    product("00DB", "HybridLite P02", (2800, 6500), (0, 0), true, false, false),
    product("00DC", "LC500R II", (1800, 10000), (-100, 100), true, true, true),
    product("00DD", "LC500R Mini II", (1800, 10000), (-100, 100), true, true, true),
    product("00DE", "FL600BI", (2800, 6500), (0, 0), true, false, false),
    product("00DF", "FL400BI", (2800, 6500), (0, 0), true, false, false),
];

/// Unknown model: treated as a bi-colour COB.
pub const FALLBACK: Product = product("", "神牛Godox", (2700, 6500), (0, 0), true, false, false);

/// Case- and whitespace-insensitive lookup by advertised product code.
// Searched from the end: Kotlin built these maps with associateBy, where the last duplicate wins.
pub fn product_by_radio_id(radio_id: &str) -> Option<Product> {
    let key = radio_id.trim().to_uppercase();
    PRODUCTS.into_iter().rev().find(|p| p.radio_id == key)
}

/// Case- and whitespace-insensitive lookup by model / advertising name.
pub fn product_by_model(model: &str) -> Option<Product> {
    let key = model.trim().to_uppercase();
    PRODUCTS.into_iter().rev().find(|p| p.model.to_uppercase() == key)
}

pub fn resolve_product(radio_id: Option<&str>, model: Option<&str>) -> Product {
    radio_id
        .and_then(product_by_radio_id)
        .or_else(|| model.and_then(product_by_model))
        .unwrap_or(FALLBACK)
}
