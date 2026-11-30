package com.zerok.lighthub.driver.gcsync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GcsyncFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun builds24BytePayload() {
        val address = GcsyncFrame.addressFromHex("1A:2B:3C")
        assertArrayEquals(hex(0x1A, 0x2B, 0x3C, 0, 0, 0), address)
        val frame = GcsyncFrame.build(0x01, address, 0x07, GcsyncFrame.CMD_BRIGHTNESS, hex(0, 2, 0, 50, 0))
        assertArrayEquals(
            hex(0xFE, 0xDA, 0x7E, 0xCA, 0x01, 0x05, 0x1A, 0x2B, 0x3C, 0x00, 0x00, 0x00, 0x07, 0x43, 0x00, 0x02, 0x00, 50, 0, 0, 0, 0, 0, 0),
            frame,
        )
    }

    @Test
    fun cctStep() {
        val address = GcsyncFrame.addressFromHex("1A2B3C")
        val frame = GcsyncFrame.cct(0, address, 0, 5600)
        assertEquals(0x46, frame[13].toInt() and 0xFF)
        assertEquals(76, frame[16].toInt() and 0xFF)
    }

    @Test
    fun hsiParams() {
        val frame = GcsyncFrame.hsi(0, GcsyncFrame.addressFromHex("1A2B3C"), 0, 300, 80, 60)
        assertArrayEquals(hex(0x01, 0x02, 0x2C, 80, 60), frame.copyOfRange(14, 19))
    }
}
