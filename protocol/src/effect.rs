//! Mirrors Kotlin `core.model.EffectType`: same variants, same order, same names.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EffectType {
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

use EffectType::*;

impl EffectType {
    pub const ALL: [EffectType; 22] = [
        Flash, FlashFast, TvScreen, Strobe1, Strobe2, Strobe3, GcM01, GcM02, GcM03, GcM04, GcM05, GcM06,
        GcM07, GcM08, GcM09, GcM10, GcM11, GcM12, GcM21, GcM22, GcM23, GcM24,
    ];

    /// The LTF / BSC effects (Kotlin `EffectType.LEGACY`).
    pub const LEGACY: [EffectType; 6] = [Flash, FlashFast, TvScreen, Strobe1, Strobe2, Strobe3];

    /// The Kotlin enum name, e.g. `FLASH_FAST`.
    pub fn name(self) -> &'static str {
        match self {
            Flash => "FLASH",
            FlashFast => "FLASH_FAST",
            TvScreen => "TV_SCREEN",
            Strobe1 => "STROBE_1",
            Strobe2 => "STROBE_2",
            Strobe3 => "STROBE_3",
            GcM01 => "GC_M01",
            GcM02 => "GC_M02",
            GcM03 => "GC_M03",
            GcM04 => "GC_M04",
            GcM05 => "GC_M05",
            GcM06 => "GC_M06",
            GcM07 => "GC_M07",
            GcM08 => "GC_M08",
            GcM09 => "GC_M09",
            GcM10 => "GC_M10",
            GcM11 => "GC_M11",
            GcM12 => "GC_M12",
            GcM21 => "GC_M21",
            GcM22 => "GC_M22",
            GcM23 => "GC_M23",
            GcM24 => "GC_M24",
        }
    }

    pub fn from_name(name: &str) -> Option<Self> {
        Self::ALL.into_iter().find(|e| e.name() == name)
    }

    /// GCSync effect number; `None` for other brands' effects.
    pub fn gcsync_index(self) -> Option<i32> {
        let i = self as i32;
        match self {
            GcM01 | GcM02 | GcM03 | GcM04 | GcM05 | GcM06 | GcM07 | GcM08 | GcM09 | GcM10 | GcM11 | GcM12 => {
                Some(i - GcM01 as i32 + 1)
            }
            GcM21 | GcM22 | GcM23 | GcM24 => Some(i - GcM21 as i32 + 21),
            _ => None,
        }
    }

    /// Only colour (HSI) lights support it: GCSync's second group, 21..24.
    pub fn color_only(self) -> bool {
        matches!(self, GcM21 | GcM22 | GcM23 | GcM24)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn gcsync_indexes() {
        assert_eq!(Flash.gcsync_index(), None);
        assert_eq!(GcM01.gcsync_index(), Some(1));
        assert_eq!(GcM12.gcsync_index(), Some(12));
        assert_eq!(GcM21.gcsync_index(), Some(21));
        assert_eq!(GcM24.gcsync_index(), Some(24));
        assert!(EffectType::ALL.iter().all(|e| EffectType::from_name(e.name()) == Some(*e)));
    }
}
