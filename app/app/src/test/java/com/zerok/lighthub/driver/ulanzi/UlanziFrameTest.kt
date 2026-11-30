package com.zerok.lighthub.driver.ulanzi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UlanziFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun framesMatchReference() {
        assertArrayEquals(hex(0xFF, 0xA1, 0x01, 0x30, 0x30, 0xAA), UlanziFrame.query())
        assertArrayEquals(hex(0xFF, 0xA1, 0x01, 0x00, 0x00, 0xAA), UlanziFrame.power(true))
        assertArrayEquals(hex(0xFF, 0xA1, 0x01, 0x01, 0x01, 0xAA), UlanziFrame.power(false))
        assertArrayEquals(hex(0xFF, 0xA2, 0x01, 0x32, 0x32, 0xAA), UlanziFrame.brightness(50))
        assertArrayEquals(hex(0xFF, 0xA3, 0x02, 0x15, 0xE0, 0xF5, 0xAA), UlanziFrame.cct(5600))
        assertArrayEquals(hex(0xFF, 0xA4, 0x03, 0x00, 0xC8, 0x3F, 0x07, 0xAA), UlanziFrame.hsi(200, 63))
        assertArrayEquals(hex(0xFF, 0xA5, 0x01, 0x00, 0x00, 0xAA), UlanziFrame.tint(-10))
        assertArrayEquals(hex(0xFF, 0xA5, 0x01, 0x14, 0x14, 0xAA), UlanziFrame.tint(10))
    }

    @Test
    fun statusParsesBrightnessCctAndRange() {
        val status = byteArrayOf(
            0xFF.toByte(), 0xB1.toByte(), 0x13, 50, 0x15, 0xE0.toByte(), 0x00, 0xC8.toByte(), 0x3F,
            0x00, 0x02, 0x01, 0x0A, 0x8C.toByte(), 0x19, 0x64, 0x01, 0x00, 0x64,
        )
        val parsed = UlanziFrame.parseStatus(status)
        assertNotNull(parsed)
        parsed!!
        assertEquals(true, parsed.power)
        assertEquals(50, parsed.brightness)
        assertEquals(5600, parsed.kelvin)
        assertEquals(200, parsed.hue)
        assertEquals(63, parsed.saturation)
        assertEquals(2700, parsed.minKelvin)
        assertEquals(6500, parsed.maxKelvin)
        assertEquals(100, parsed.brightnessMax)
        assertEquals(UlanziFrame.MODE_CCT, parsed.mode)
    }

    @Test
    fun statusRejectsOtherFrames() {
        assertEquals(null, UlanziFrame.parseStatus(byteArrayOf(1, 2, 3)))
        assertEquals(null, UlanziFrame.parseStatus(ByteArray(19) { 0x00 }))
    }
}
