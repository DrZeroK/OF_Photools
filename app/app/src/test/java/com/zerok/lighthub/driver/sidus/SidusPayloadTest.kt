package com.zerok.lighthub.driver.sidus

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SidusPayloadTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    private fun check(expected: ByteArray, actual: ByteArray) =
        assertArrayEquals(expected, actual)

    @Test
    fun onOffMatchesAmaranApp() {
        check(hex(0xE9, 0, 0, 0, 0, 0, 0, 0x40, 0x08, 0xA1), SidusPayload.onOff(true))
        check(hex(0xA9, 0, 0, 0, 0, 0, 0, 0x00, 0x08, 0xA1), SidusPayload.onOff(false))
    }

    @Test
    fun cctLayout() {
        // new CCTProtocol(180, 560, 100, 0): 18 %, 5600 K, GM 100 (neutral), sleep mode 1
        check(hex(0x14, 0x01, 0, 0, 0, 0x40, 0x01, 0x23, 0x2D, 0x82), SidusPayload.cct(180, 5600))
        // 100 %, 3200 K, GM 150 with fine GM flag
        check(hex(0xEF, 0x01, 0, 0, 0, 0x58, 0x06, 0x14, 0xFA, 0x82), SidusPayload.cct(1000, 3200, gm = 150, gmFlag = 1))
    }

    @Test
    fun hsiLayout() {
        check(hex(0x3E, 0x01, 0, 0, 0, 0x1C, 0x14, 0x0F, 0x7D, 0x81), SidusPayload.hsi(500, 120, 80))
    }

    @Test
    fun brightnessAndFan() {
        check(hex(0xCA, 0, 0, 0, 0, 0, 0, 0x80, 0xBB, 0x8F), SidusPayload.brightness(750))
        check(hex(0x8D, 0, 0, 0, 0, 0, 0, 0x00, 0x04, 0x89), SidusPayload.fanSpeed(4))
        check(hex(0x0B, 0x01, 0, 0, 0, 0, 0, 0x00, 0x00, 0x0A), SidusPayload.getPower())
    }

    @Test
    fun checksumIsSumOfPayloadBytes() {
        val p = SidusPayload.onOff(true)
        assertEquals(p[0].toInt() and 0xFF, p.drop(1).sumOf { it.toInt() and 0xFF } and 0xFF)
    }

    @Test
    fun parsesCommandAndOperaType() {
        assertEquals(33, SidusPayload.commandType(SidusPayload.onOff(true)))
        assertEquals(1, SidusPayload.operaType(SidusPayload.onOff(true)))
        assertEquals(0, SidusPayload.operaType(SidusPayload.getPower()))
    }
}
