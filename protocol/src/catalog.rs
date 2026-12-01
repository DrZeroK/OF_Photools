//! Per-brand product tables for the "add device" flow (Kotlin `core.model.ProductCatalog`).
//!
//! Models of one brand differ in what they can control and in their kelvin range; the device is
//! created with the capabilities its chosen product declares. Texts are shown to users as-is.

/// Same variants and order as Kotlin `Capability`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Capability {
    Brightness,
    Cct,
    Gm,
    Hsi,
    Fan,
    Effects,
}

impl Capability {
    /// The Kotlin enum name.
    pub fn name(self) -> &'static str {
        match self {
            Self::Brightness => "BRIGHTNESS",
            Self::Cct => "CCT",
            Self::Gm => "GM",
            Self::Hsi => "HSI",
            Self::Fan => "FAN",
            Self::Effects => "EFFECTS",
        }
    }
}

use Capability::*;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ProductOption {
    /// Shown in the list and used as the default device name (e.g. "影器 GC150").
    pub model: &'static str,
    /// Subtitle: power, kelvin range and the like.
    pub detail: &'static str,
    /// In Kotlin `Capability` order.
    pub capabilities: &'static [Capability],
    pub min_kelvin: i32,
    pub max_kelvin: i32,
    /// The scanned advertising name is appended to this; `None` = use the advertising name as is.
    pub name_prefix: Option<&'static str>,
}

const fn option(
    model: &'static str,
    detail: &'static str,
    capabilities: &'static [Capability],
    min_kelvin: i32,
    max_kelvin: i32,
    name_prefix: &'static str,
) -> ProductOption {
    ProductOption { model, detail, capabilities, min_kelvin, max_kelvin, name_prefix: Some(name_prefix) }
}

// Nanlink: the wand is an RGBW tube (2700–7500 K, G/M ±150, 13 scene effects); other models are generic bi-colour.
const NANLINK: [ProductOption; 2] = [
    option("wand 豌豆", "全彩棒灯 · 2700–7500K · G/M ±150 · 场景特效", &[Brightness, Cct, Gm, Hsi, Effects], 2700, 7500, "南光 "),
    option("其它南光灯具", "双色温 · 2700–6500K", &[Brightness, Cct], 2700, 6500, "南光 "),
];

// GCSync: one 16-byte broadcast frame for all; every model has white effects M1–M12, they differ in
// adjustable kelvin and colour (HSI + colour effects M21–M24).
const GCSYNC: [ProductOption; 6] = [
    option("GC150", "150W 双色温 · 2700–6500K · 特效 M1–M12", &[Brightness, Cct, Effects], 2700, 6500, "影器 "),
    option("GC60（单色温）", "60W · 色温固定 5600K · 特效 M1–M12", &[Brightness, Effects], 5600, 5600, "影器 "),
    option("GC60（双色温）", "60W 双色温 · 2700–6500K · 特效 M1–M12", &[Brightness, Cct, Effects], 2700, 6500, "影器 "),
    option("GC30", "30W 双色温 · 2700–6500K · 特效 M1–M12", &[Brightness, Cct, Effects], 2700, 6500, "影器 "),
    option(
        "GCA30C",
        "金乌 Air 30C RGB 气柱灯 · 2700–6500K · 特效 M1–M12 + 彩色 M21–M24",
        &[Brightness, Cct, Hsi, Effects],
        2700,
        6500,
        "影器 ",
    ),
    option("其它 GC 灯具", "亮度 / 色温 / HSI / 特效（型号决定特效组）", &[Brightness, Cct, Hsi, Effects], 2700, 6500, "影器 "),
];

// LTF MODE1 (direct GATT): Mi150 is a 150 W bi-colour panel.
const LTF: [ProductOption; 2] = [
    option("Mi150（双色温）", "150W 双色温 · 2700–6500K", &[Brightness, Cct], 2700, 6500, "轻装时代 "),
    option("其它 LTF / LYD 灯具", "双色温 + 全彩 + 特效（按广播帧能力）", &[Brightness, Cct, Hsi, Effects], 2700, 6500, "轻装时代 "),
];

/// MODE2 (remote broadcast) models switchable on the detail page. The frame does not depend on the
/// model; it only decides which controls are offered and the kelvin range (MODE2 allows 2500–9900 K).
const LYD_MODE2: [ProductOption; 2] = [
    option("Mi150（双色温）", "150W 双色温 · 2700–6500K · 色温 / 特效", &[Brightness, Cct, Effects], 2700, 6500, "轻装时代 "),
    option(
        "其它 LTF / LYD 灯具",
        "双色温 2500–9900K + 全彩 HSI + 特效（MODE2 协议全范围）",
        &[Brightness, Cct, Hsi, Effects],
        2500,
        9900,
        "轻装时代 ",
    ),
];

/// Products of a brand, by its Kotlin `Brand` name; brands without a table return none.
pub fn of(brand: &str) -> &'static [ProductOption] {
    match brand {
        "NANLINK" => &NANLINK,
        "GCSYNC" => &GCSYNC,
        "LTF" => &LTF,
        _ => &[],
    }
}

pub fn lyd_mode2() -> &'static [ProductOption] {
    &LYD_MODE2
}

/// Old or freshly added MODE2 devices without a model use the last (generic, full-featured) entry.
pub fn default_lyd_mode2() -> ProductOption {
    LYD_MODE2[LYD_MODE2.len() - 1]
}

/// The only product of a brand, so the user can skip the choice.
pub fn single(brand: &str) -> Option<ProductOption> {
    match of(brand) {
        [only] => Some(*only),
        _ => None,
    }
}
