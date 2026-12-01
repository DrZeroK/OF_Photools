//! LightHub light-control protocol core.
//!
//! A byte-exact port of the Android app's frame encoders and decoders
//! (`app/app/src/main/java/com/zerok/lighthub/driver/**/*Frame.kt` and friends).
//! It only turns parameters into bytes and bytes into values; Bluetooth I/O stays on each platform.
//!
//! `tests/golden.txt` is written by the Kotlin `ProtocolGoldenTest`; `tests/golden.rs` checks every
//! vector against this crate, so the Kotlin and Rust encoders cannot drift apart silently.
//!
//! `no_std` + `alloc`, so the same code can run on the ESP32-S3 bridge.
#![cfg_attr(not(test), no_std)]

extern crate alloc;

pub mod catalog;
pub mod console;
pub mod effect;
pub mod gcsync;
pub mod godox;
pub mod jinbei;
pub mod ltf;
pub mod lumin;
pub mod lyd;
pub mod nanlink;
pub mod pacer;
pub mod sidus;
pub mod sjty;
pub mod ulanzi;
pub mod viltrox;
pub mod wftx;
pub mod yongnuo;
pub mod zhiyun;

/// An argument the protocol cannot encode (where the Kotlin code throws from `require`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct InvalidArgument(pub &'static str);

pub type Result<T> = core::result::Result<T, InvalidArgument>;

/// Kotlin `Math.round(a / b)` (halves round up) for integers, without floating point.
pub(crate) fn round_div(a: i64, b: i64) -> i64 {
    (2 * a + b).div_euclid(2 * b)
}

/// Lowercase hex, as the Kotlin code's `"%02x".format(...)`.
pub fn hex(bytes: &[u8]) -> alloc::string::String {
    use core::fmt::Write;
    let mut out = alloc::string::String::with_capacity(bytes.len() * 2);
    for b in bytes {
        let _ = write!(out, "{b:02x}");
    }
    out
}

#[cfg(test)]
mod tests {
    #[test]
    fn round_div_matches_math_round() {
        for a in -500i64..500 {
            for b in [1i64, 7, 10, 38, 100] {
                assert_eq!(super::round_div(a, b), ((a as f64) / (b as f64) + 0.5).floor() as i64, "{a}/{b}");
            }
        }
    }
}
