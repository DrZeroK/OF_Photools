package com.zerok.lighthub.driver

import com.zerok.lighthub.driver.jinbei.JinbeiFrame
import com.zerok.lighthub.driver.lumin.LuminFrame
import com.zerok.lighthub.driver.viltrox.ViltroxFrame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** 印迹 / 金贝 / 唯卓仕 三家的厂商帧，期望值按参考实现（Multi-brand light link 1.0.20）的口径算出。 */
class MeshBrandFramesTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun luminFrames() {
        assertArrayEquals(hex(0x0D, 0x01, 0x0E, 0x00), LuminFrame.power(true))
        assertArrayEquals(hex(0x0D, 0x00, 0x0D, 0x00), LuminFrame.power(false))
        assertArrayEquals(hex(0x01, 0xE0, 0x15, 0x64, 0x5A, 0x01), LuminFrame.cct(5600, 0))
        assertArrayEquals(hex(0x02, 0xC8, 0x00, 0x3F, 0x09, 0x01), LuminFrame.hsi(200, 63))
        assertArrayEquals(hex(0x00, 0xE8, 0x03, 0x01, 0xEC, 0x00), LuminFrame.brightness(1000, 1))
        assertEquals(0xAE86C0, LuminFrame.SEND_OPCODE)
    }

    @Test
    fun jinbeiFrames() {
        assertArrayEquals(hex(0x7E, 0x01, 0x03, 0x01, 0x7E), JinbeiFrame.power(true))
        assertArrayEquals(hex(0x7E, 0x03, 0x03, 0x01, 0x7E), JinbeiFrame.power(false))
        assertArrayEquals(hex(0x7E, 0x0F, 0x03, 0x32, 0x7E), JinbeiFrame.brightness(50))
        assertArrayEquals(hex(0x7E, 0x0B, 0x03, 0x38, 0x7E), JinbeiFrame.cct(5600))
        assertArrayEquals(hex(0x7E, 0x13, 0x03, 0x0F, 0x7E), JinbeiFrame.tint(5))
        assertArrayEquals(hex(0x7E, 0x0D, 0x05, 0x00, 0xC8, 0x3F, 0x7E), JinbeiFrame.hsi(200, 63))
        assertArrayEquals(hex(0x7E, 0x3D, 0x03, 0x01, 0x7E), JinbeiFrame.mode(1))
        assertEquals(0x005DCA, JinbeiFrame.SEND_OPCODE)
    }

    @Test
    fun viltroxFrames() {
        assertArrayEquals(hex(0xB2, 0x64, 0x38, 0x00), ViltroxFrame.control(true, 50, 5600, 0))
        assertArrayEquals(hex(0x00, 0x64, 0x38, 0x00), ViltroxFrame.control(false, 0, 5600, 0))
        assertArrayEquals(hex(0xE4, 0x00, 0x55, 0x00), ViltroxFrame.control(true, 100, 8500, -100))
        assertEquals(0x0002C0, ViltroxFrame.SEND_OPCODE)
    }
}
