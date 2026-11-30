package com.zerok.lighthub.driver.sjty

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class SjtyFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun powerFrame() {
        assertArrayEquals(hex(0xCC, 0xF1, 1, 0, 0, 0, 0, 0, 0, 0, 0xFF), SjtyFrame.power(true))
        assertArrayEquals(hex(0xCC, 0xF1, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF), SjtyFrame.power(false))
    }

    @Test
    fun brightnessAndGm() {
        assertArrayEquals(hex(0xCC, 0xF3, 75, 0, 0, 0, 0, 0, 0, 0, 0xFF), SjtyFrame.brightness(75))
        // GM progress (-50..50) is sent as progress + 50
        assertArrayEquals(hex(0xCC, 0xF5, 30, 0, 0, 0, 0, 0, 0, 0, 0xFF), SjtyFrame.greenMagenta(-20))
    }
}
