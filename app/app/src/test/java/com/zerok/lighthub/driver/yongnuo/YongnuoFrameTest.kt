package com.zerok.lighthub.driver.yongnuo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class YongnuoFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun queryAndPowerFrames() {
        assertArrayEquals(hex(0xAE, 0x22, 0x04, 0x56), YongnuoFrame.query())
        assertArrayEquals(hex(0xAE, 0x01, 0x06, 0x03, 0x01, 0x56), YongnuoFrame.power(3, true))
        assertArrayEquals(hex(0xAE, 0x01, 0x06, 0x03, 0x00, 0x56), YongnuoFrame.power(3, false))
    }

    @Test
    fun cctIntegerAndDecimalFrames() {
        assertArrayEquals(
            hex(0xAE, 0x03, 0x0A, 0x05, 0x15, 0xE0, 0x32, 0x00, 0x64, 0x56),
            YongnuoFrame.cct(channel = 5, kelvin = 5600, percent = 50, tenths = 0, decimal = false),
        )
        assertArrayEquals(
            hex(0xAE, 0x03, 0x09, 0x05, 0x15, 0xE0, 0x32, 0xA0, 0x05, 0x56),
            YongnuoFrame.cct(channel = 5, kelvin = 5600, percent = 50, tenths = 5, decimal = true),
        )
    }

    @Test
    fun hsiAndTintFrames() {
        assertArrayEquals(
            hex(0xAE, 0x07, 0x09, 0x05, 0x00, 0xC8, 0x3F, 0x32),
            YongnuoFrame.hsi(channel = 5, hue = 200, saturation = 63, percent = 50),
        )
        assertArrayEquals(
            hex(0xAE, 0x0F, 0x07, 0x05, 0xFD, 0x56),
            YongnuoFrame.tint(channel = 5, correction = -3),
        )
    }

    @Test
    fun statusGivesChannelAndProductCode() {
        val reply = hex(0xAE, 0x23, 0x0F, 0x04, 0x1C, 0x00, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val parsed = YongnuoFrame.parseStatus(reply)
        assertEquals(3, parsed?.channel)
        assertEquals(0x041C, parsed?.productCode)
        assertEquals(true, YONGNUO_DECIMAL_PRODUCTS.contains(parsed!!.productCode))
    }
}
