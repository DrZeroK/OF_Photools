package com.zerok.lighthub.driver.zhiyun

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 智云 ZYLink 帧：`24 3C len type seq cmd payload crc`，CRC-16/CCITT（poly 0x1021，初值 0）。 */
class ZhiyunFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun requestsMatchReferenceBytes() {
        assertArrayEquals(hex(0x24, 0x3C, 0x06, 0x00, 0x00, 0x01, 0x01, 0x00, 0x05, 0x20, 0x72, 0x07), ZhiyunFrame.queryDeviceId(1))
        assertArrayEquals(hex(0x24, 0x3C, 0x06, 0x00, 0x00, 0x01, 0x01, 0x00, 0x03, 0x20, 0xD4, 0xAD), ZhiyunFrame.queryDeviceInfo(1))
        assertArrayEquals(
            hex(0x24, 0x3C, 0x0B, 0x00, 0x00, 0x01, 0x02, 0x00, 0x02, 0x10, 0x03, 0x80, 0x01, 0xE0, 0x15, 0xB9, 0x85),
            ZhiyunFrame.temperature(2, 0x8003, 5600),
        )
        assertArrayEquals(
            hex(0x24, 0x3C, 0x0D, 0x00, 0x00, 0x01, 0x03, 0x00, 0x01, 0x10, 0x03, 0x80, 0x01, 0x00, 0x00, 0x48, 0x42, 0x08, 0xE7),
            ZhiyunFrame.brightness(3, 0x8003, 50.0),
        )
        assertArrayEquals(
            hex(0x24, 0x3C, 0x0D, 0x00, 0x00, 0x01, 0x04, 0x00, 0x01, 0x10, 0x01, 0x80, 0x00, 0x00, 0x00, 0x00, 0x00, 0xE4, 0xE8),
            ZhiyunFrame.query(4, ZhiyunFrame.CMD_BRIGHTNESS, 0x8001),
        )
    }

    @Test
    fun parsesRepliesAcrossChunks() {
        val request = ZhiyunFrame.encode(2, ZhiyunFrame.CMD_TEMPERATURE, hex(0x03, 0x80, 0x00, 0xE0, 0x15))
        ZhiyunFrame.putLe16(request, 4, ZhiyunFrame.TYPE_REPLY)
        ZhiyunFrame.putLe16(request, request.size - 2, ZhiyunFrame.crc16(request, 4, request.size - 2))

        val (rest, first) = ZhiyunFrame.parse(ByteArray(0), request.copyOfRange(0, 7))
        assertEquals(7, rest.size)
        assertEquals(0, first.size)
        val (rest2, frames) = ZhiyunFrame.parse(rest, request.copyOfRange(7, request.size))
        assertEquals(0, rest2.size)
        assertEquals(1, frames.size)
        assertEquals(ZhiyunFrame.TYPE_REPLY, frames[0].type)
        assertEquals(2, frames[0].sequence)
        assertEquals(ZhiyunFrame.CMD_TEMPERATURE, frames[0].command)
        assertEquals(5600, ZhiyunFrame.readTemperature(frames[0], 0x8003))
    }

    @Test
    fun readsBrightnessAndDeviceId() {
        val frame = ZhiyunFrame.encode(7, ZhiyunFrame.CMD_BRIGHTNESS, hex(0x03, 0x80, 0x00, 0x00, 0x00, 0x48, 0x42))
        val parsed = ZhiyunFrame.parse(ByteArray(0), frame).second.single()
        // 请求帧 type=0x0100，不算回读
        assertNull(ZhiyunFrame.readBrightness(parsed, 0x8003))

        val reply = applyType(frame)
        assertEquals(50.0, ZhiyunFrame.readBrightness(reply, 0x8003)!!, 0.001)
        assertNull(ZhiyunFrame.readBrightness(reply, 0x8001))

        val id = applyType(ZhiyunFrame.encode(9, ZhiyunFrame.CMD_DEVICE_ID, hex(0x03, 0x80)))
        assertEquals(0x8003, ZhiyunFrame.readDeviceId(id))
    }

    @Test
    fun normalizesSettings() {
        assertEquals(5600, ZhiyunFrame.normalizeKelvin(5612))
        assertEquals(2700, ZhiyunFrame.normalizeKelvin(1000))
        assertEquals(6500, ZhiyunFrame.normalizeKelvin(9000))
        assertEquals(100, ZhiyunFrame.normalizeBrightness(130))
        assertEquals("PL103", ZhiyunProducts.productCode("MOLUS G60"))
        assertEquals("PL105", ZhiyunProducts.productCode("ZHIYUN MOLUS X100-1A2B"))
        assertEquals("PL105", ZhiyunProducts.productCode("PL105_1A2B"))
        assertNull(ZhiyunProducts.productCode("MOLUS G200"))
    }

    /** 把请求帧的 type 改成回复，重算 CRC，模拟设备回包。 */
    private fun applyType(frame: ByteArray): ZhiyunFrame.Frame {
        val copy = frame.copyOf()
        ZhiyunFrame.putLe16(copy, 4, ZhiyunFrame.TYPE_REPLY)
        ZhiyunFrame.putLe16(copy, copy.size - 2, ZhiyunFrame.crc16(copy, 4, copy.size - 2))
        return ZhiyunFrame.parse(ByteArray(0), copy).second.single()
    }
}
