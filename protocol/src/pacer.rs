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
        let start = match self.last_sent_at {
            None => now_millis,
            // A different command may replace the previous frame only after its air time.
            Some(previous) if self.last_command != Some(command) => (previous + self.air_millis).max(now_millis),
            // The same command replaces the previous frame, but no earlier than that frame's own slot:
            // while it is still queued behind another command, going out now would cut that command short.
            Some(previous) => previous.max(now_millis),
        };
        self.last_command = Some(command);
        // Later frames line up after the moment this one actually starts airing.
        self.last_sent_at = Some(start);
        Ok(start - now_millis)
    }

    /// Forget the rhythm after advertising stops or the light reconnects.
    pub fn reset(&mut self) {
        self.last_command = None;
        self.last_sent_at = None;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn frame(cmd: u8) -> [u8; 16] {
        let mut f = [0u8; 16];
        f[CMD_INDEX] = cmd;
        f
    }

    #[test]
    fn a_dragged_slider_waits_for_its_queued_slot() {
        let mut p = FramePacer::new(600);
        assert_eq!(p.gap_before(&frame(0x41), 0), Ok(0)); // on: airs 0..600
        assert_eq!(p.gap_before(&frame(0x43), 5), Ok(595)); // brightness queued for 600
        // Dragging again before 600 must not jump the queue and cut "on" short.
        assert_eq!(p.gap_before(&frame(0x43), 10), Ok(590));
        // The next different command still counts from the brightness slot.
        assert_eq!(p.gap_before(&frame(0x46), 20), Ok(1180));
    }

    #[test]
    fn same_command_after_its_slot_passes_straight_through() {
        let mut p = FramePacer::new(600);
        p.gap_before(&frame(0x41), 0).unwrap();
        assert_eq!(p.gap_before(&frame(0x43), 5), Ok(595));
        assert_eq!(p.gap_before(&frame(0x43), 700), Ok(0));
        assert_eq!(p.gap_before(&frame(0x43), 710), Ok(0));
        assert_eq!(p.gap_before(&frame(0x46), 720), Ok(590)); // 600 after the last brightness frame
    }
}
