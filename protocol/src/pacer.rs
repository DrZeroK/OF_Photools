//! Air-time pacing for one-way broadcast commands (Kotlin `driver.gcsync.FramePacer`).
//!
//! GCSync has a single advertising set; a new command replaces the advertised data in place, and the
//! controller repeats the current data every 100–131 ms. Two different commands sent a few ms apart
//! can mean the first never reaches the air. Consecutive frames of the same command (a dragged
//! slider) are not queued: the later one is meant to replace the earlier.

use crate::{InvalidArgument, Result};

/// Index of the command byte in the 16-byte GCSync payload.
pub const CMD_INDEX: usize = 10;

#[derive(Debug, Clone)]
pub struct FramePacer {
    /// How long a frame must stay on air before another command may replace it (ms).
    air_millis: i64,
    last_command: Option<u8>,
    last_sent_at: Option<i64>,
}

impl FramePacer {
    pub fn new(air_millis: i64) -> Self {
        Self { air_millis, last_command: None, last_sent_at: None }
    }

    /// Records that `frame` is about to go on air and returns how long to wait before writing it.
    /// `now_millis` is a monotonic clock; only differences matter.
    pub fn gap_before(&mut self, frame: &[u8], now_millis: i64) -> Result<i64> {
        let command = *frame.get(CMD_INDEX).ok_or(InvalidArgument("frame too short for its command byte"))?;
        let wait = match self.last_sent_at {
            Some(previous) if self.last_command != Some(command) => (self.air_millis - (now_millis - previous)).max(0),
            _ => 0,
        };
        self.last_command = Some(command);
        // The queued wait is part of when this frame starts airing; later frames line up after it.
        self.last_sent_at = Some(now_millis + wait);
        Ok(wait)
    }

    /// Forget the rhythm after advertising stops or the light reconnects.
    pub fn reset(&mut self) {
        self.last_command = None;
        self.last_sent_at = None;
    }
}
