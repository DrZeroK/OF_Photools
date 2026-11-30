package com.zerok.lighthub.driver.godox

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GodoxFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    /**
     * 期望值由 Multi-brand light link 1.0.20 的 godox-protocol.js 在 node 里直接跑出来，
     * 用例里的型号对应同一份 products 表的 radioId。
     */
    @Test
    fun powerFramesMatchReference() {
        assertArrayEquals(hex(0xFE, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x7F), GodoxFrame.power(true))
        assertArrayEquals(hex(0xFE, 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x48), GodoxFrame.power(false))
    }

    @Test
    fun cctFrameWithoutTint() {
        // SL60IID (0039)，37%、5600K、无 tint
        assertArrayEquals(
            hex(0xF0, 0x25, 0x38, 0x32, 0x00, 0x00, 0x00, 0xEC),
            GodoxFrame.cct(brightness = 37, decimal = 0, kelvin = 5600, tint = 0),
        )
    }

    @Test
    fun cctFrameWithPositiveTint() {
        // M300R (008C)，100%、7500K、tint +25
        assertArrayEquals(
            hex(0xF0, 0x64, 0x4B, 0x4B, 0x00, 0x19, 0x00, 0xE8),
            GodoxFrame.cct(brightness = 100, decimal = 0, kelvin = 7500, tint = 25),
        )
    }

    @Test
    fun cctFrameWithNegativeTintAndDecimal() {
        // P300R (004D)，33.3%、4300K、tint −100
        assertArrayEquals(
            hex(0xF0, 0x21, 0x2B, 0xCE, 0x00, 0x9C, 0x03, 0x0D),
            GodoxFrame.cct(brightness = 33, decimal = 3, kelvin = 4300, tint = -100),
        )
    }

    @Test
    fun hsiFrameMatchesReference() {
        // LC500R II (00DC)，12.5%、H200、S63
        assertArrayEquals(
            hex(0xF1, 0x0C, 0xC8, 0x00, 0x3F, 0x00, 0x05, 0xA6),
            GodoxFrame.hsi(brightness = 12, decimal = 5, hue = 200, saturation = 63),
        )
    }

    @Test
    fun crc8MaximMatchesVendorSample() {
        // CRC8Util.main(): 240, 209, 03, 02, 50, 00
        assertEquals(154, GodoxFrame.crc8(hex(240, 209, 3, 2, 50, 0)))
    }

    @Test
    fun brightnessPairRoundsUnlessFractional() {
        assertEquals(37 to 0, GodoxFrame.brightnessPair(375, fractional = false))
        assertEquals(37 to 5, GodoxFrame.brightnessPair(375, fractional = true))
        assertEquals(100 to 0, GodoxFrame.brightnessPair(1000, fractional = true))
    }

    @Test
    fun productTableResolvesByIdAndName() {
        val sl60 = GodoxProducts.byRadioId("0039")
        assertEquals("SL60IID", sl60?.model)
        assertEquals(5600, sl60?.maxKelvin)
        assertEquals(sl60, GodoxProducts.byModel("sl60iid"))
        assertEquals(GodoxProducts.fallback, GodoxProducts.resolve("FFFF", "Unknown"))
        assertEquals(218, GodoxProducts.all.size)
    }
}
