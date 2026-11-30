package com.zerok.lighthub.driver.godox

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GodoxFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun crc8MaximMatchesVendorSample() {
        // CRC8Util.main(): 240, 209, 03, 02, 50, 00
        assertEquals(154, GodoxFrame.crc8(hex(240, 209, 3, 2, 50, 0)))
    }

    @Test
    fun switchFrames() {
        assertArrayEquals(hex(0xFE, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x7F), GodoxFrame.power(true))
        assertArrayEquals(hex(0xFE, 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x48), GodoxFrame.power(false))
    }

    @Test
    fun cctFrame() {
        // changeLightCCT(addr, 180, 255, 50, 100, -1, -1)
        val frame = GodoxFrame.cct(180, 255, 50, 100)
        assertArrayEquals(hex(0xF0, 180, 50, 100, 0xFF, 0xFF, 0xFF, GodoxFrame.crc8(frame.dropLast(1).toByteArray())), frame)
        assertEquals(8, frame.size)
    }

    @Test
    fun v3LengthAndChecksum() {
        val frame = GodoxFrame.v3(0x10, hex(1, 2, 3))
        assertEquals(6, frame.size)
        assertEquals(6, frame[1].toInt())
        assertEquals(GodoxFrame.crc8(frame.dropLast(1).toByteArray()), frame.last().toInt() and 0xFF)
    }
}
