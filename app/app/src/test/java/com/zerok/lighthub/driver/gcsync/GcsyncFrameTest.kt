package com.zerok.lighthub.driver.gcsync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 每条用例的期望值都来自 GC30 真机 + 官方 App 3.x 的 btsnoop HCI 抓包，
 * 改动帧结构时这些字节必须保持一致，否则等于悄悄改了协议。
 *
 * 2026-12-01 复核：开关方向以「一加 12 + 官方 App / 片场灯光台 1.0.22 受控空口抓包」为准，
 * 开灯 = 0x41、关灯 = 0x42。早期测试把两者写反（依据 marks.txt 的人工标注，该标注记反了）。
 */
class GcsyncFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    private val addr = GcsyncFrame.addressFromHex("49:70:01")
    private val group = GcsyncFrame.GROUP_DEFAULT

    @Test
    fun addressIsThreeBytes() {
        assertArrayEquals(hex(0x49, 0x70, 0x01), addr)
        assertEquals("497001", GcsyncFrame.addressToHex(addr))
    }

    @Test
    fun powerOnMatchesCapture() {
        // 官方 App 点「开灯」：7F 6D 3F 65 12 06 49 70 01 02 41 00 01 01 00 00
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x12, 0x06, 0x49, 0x70, 0x01, 0x02, 0x41, 0x00, 0x01, 0x01, 0x00, 0x00),
            GcsyncFrame.on(0x12, addr, group),
        )
    }

    @Test
    fun powerOffMatchesCapture() {
        // 官方 App 点「关灯」：7F 6D 3F 65 13 06 49 70 01 02 42 00 01 01 00 00
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x13, 0x06, 0x49, 0x70, 0x01, 0x02, 0x42, 0x00, 0x01, 0x01, 0x00, 0x00),
            GcsyncFrame.off(0x13, addr, group),
        )
    }

    @Test
    fun powerCommandBytesAreLocked() {
        // 防止方向再次被写反：原厂 App 与片场灯光台 1.0.22 双向确认
        assertEquals(0x41, GcsyncFrame.CMD_ON)
        assertEquals(0x42, GcsyncFrame.CMD_OFF)
    }

    @Test
    fun brightnessMatchesCapture() {
        // 滑条拖到 100% 后点一次“减一”，抓到的就是 0x63
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x1B, 0x06, 0x49, 0x70, 0x01, 0x02, 0x43, 0x00, 0x01, 0x00, 0x63, 0x00),
            GcsyncFrame.brightness(0x1B, addr, group, 99),
        )
    }

    @Test
    fun cctMatchesCapture() {
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x14, 0x06, 0x49, 0x70, 0x01, 0x02, 0x46, 0x00, 0x01, 0x00, 0x00, 0x00),
            GcsyncFrame.cct(0x14, addr, group, 2700),
        )
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x16, 0x06, 0x49, 0x70, 0x01, 0x02, 0x46, 0x00, 0x01, 0x64, 0x00, 0x00),
            GcsyncFrame.cct(0x16, addr, group, 6500),
        )
    }

    @Test
    fun hsiMatchesCapture() {
        // 色环点在 H=3°、S=73%、I=0%
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x1D, 0x06, 0x49, 0x70, 0x01, 0x02, 0x4A, 0x00, 0x01, 0x03, 0x49, 0x00),
            GcsyncFrame.hsi(0x1D, addr, group, 3, 73, 0),
        )
    }

    @Test
    fun hsiHueAbove255UsesHighByte() {
        // 300° = 0x012C → params[0]=01、params[2]=2C（LightLink 编码，未真机抓包）
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x1D, 0x06, 0x49, 0x70, 0x01, 0x02, 0x4A, 0x01, 0x01, 0x2C, 0x64, 0x32),
            GcsyncFrame.hsi(0x1D, addr, group, 300, 100, 50),
        )
    }

    @Test
    fun fxMatchesCapture() {
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x1F, 0x06, 0x49, 0x70, 0x01, 0x02, 0xA0, 0x00, 0x03, 0x09, 0x63, 0x64),
            GcsyncFrame.fx(0x1F, addr, group, 9, 99, 100),
        )
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x1E, 0x06, 0x49, 0x70, 0x01, 0x02, 0xA0, 0x00, 0x03, 0x0A, 0x63, 0x64),
            GcsyncFrame.fx(0x1E, addr, group, 10, 99, 100),
        )
    }

    /**
     * 「常亮」= 白光组 M1（官方 App 特效网格里 01 号图标）。
     *
     * 影器帧里没有「当前页面」这一项，从特效切回色温页时驱动发的就是这一帧：
     * `A0 00 03 01 BRI CCT档位`，一次把亮度 + 色温带回常亮白光。
     * 这条用例锁住「切页回常亮」用的编号与参数位置，改协议时不会悄悄漂。
     */
    @Test
    fun continuousWhiteIsWhiteGroupM1() {
        // 100% 亮度、5600K → 档位 (5600-2700)/38 ≈ 76 = 0x4C
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x20, 0x06, 0x49, 0x70, 0x01, 0x02, 0xA0, 0x00, 0x03, 0x01, 0x64, 0x4C),
            GcsyncFrame.fx(0x20, addr, group, 1, 100, GcsyncFrame.cctStep(5600)),
        )
        assertEquals(0x4C, GcsyncFrame.cctStep(5600))
        assertEquals(0x64, GcsyncFrame.cctStep(6500))
    }

    @Test
    fun turboMatchesCapture() {        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x24, 0x06, 0x49, 0x70, 0x01, 0x02, 0xA1, 0x00, 0x01, 0x01, 0x00, 0x00),
            GcsyncFrame.turbo(0x24, addr, group),
        )
    }

    @Test
    fun masterGroupUsesGroupOne() {
        // 设备列表上的「总控开灯」：地址不变，group 从 02 变 01
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x01, 0x06, 0x49, 0x70, 0x01, 0x01, 0x41, 0x00, 0x01, 0x01, 0x00, 0x00),
            GcsyncFrame.on(0x01, addr, GcsyncFrame.GROUP_MASTER),
        )
    }

    @Test
    fun bindMatchesCapture() {
        // 点“配对”时发出的绑定帧：目标 FF FF FF / group FE，参数里带要写入的地址和组
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x02, 0x06, 0xFF, 0xFF, 0xFF, 0xFE, 0x10, 0x49, 0x70, 0x01, 0x02, 0x00),
            GcsyncFrame.bind(0x02, addr, group),
        )
    }

    @Test
    fun unbindMatchesCapture() {
        // 同一次配对动作里跟在绑定帧后面的解绑帧，参数与绑定完全对称
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x03, 0x06, 0xFF, 0xFF, 0xFF, 0xFE, 0x11, 0x49, 0x70, 0x01, 0x02, 0x00),
            GcsyncFrame.unbind(0x03, addr, group),
        )
    }

    @Test
    fun fanAutoMatchesCapture() {
        // 风扇面板里点“自动”档
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x05, 0x06, 0x49, 0x70, 0x01, 0x02, 0xA2, 0x00, 0x01, 0x05, 0x00, 0x00),
            GcsyncFrame.fan(0x05, addr, group, GcsyncFrame.FAN_AUTO),
        )
    }

    @Test
    fun fanManualMatchesCapture() {
        // 风扇面板里点“手动”档
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x06, 0x06, 0x49, 0x70, 0x01, 0x02, 0xA2, 0x00, 0x01, 0x06, 0x00, 0x00),
            GcsyncFrame.fan(0x06, addr, group, GcsyncFrame.FAN_MANUAL),
        )
    }

    @Test
    fun fxColorMatchesCapture() {
        // 2026-12-01 一加 12 / 三星平板空口抓包：彩色组用 cmd B0，编号 21..24。
        // 21 HSI（平板）：B0 00 04 15 00 64 —— mode 04、index 0x15=21、亮度 0、速度 100
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x02, 0x06, 0x49, 0x70, 0x01, 0x02, 0xB0, 0x00, 0x04, 0x15, 0x00, 0x64),
            GcsyncFrame.fxColor(0x02, addr, group, 21, 0, 100),
        )
        // 23 警车（一加 12）：B0 00 03 17 0A 00 —— mode 03、index 0x17=23、亮度 10、速度 0
        assertArrayEquals(
            hex(0x7F, 0x6D, 0x3F, 0x65, 0x04, 0x06, 0x49, 0x70, 0x01, 0x02, 0xB0, 0x00, 0x03, 0x17, 0x0A, 0x00),
            GcsyncFrame.fxColor(0x04, addr, group, 23, 10, 0),
        )
    }

    @Test
    fun fxCommandBytesAreLocked() {
        assertEquals(0xA0, GcsyncFrame.CMD_FX)
        assertEquals(0xB0, GcsyncFrame.CMD_FX_COLOR)
        assertEquals(0x03, GcsyncFrame.MODE_FX)
        assertEquals(0x04, GcsyncFrame.MODE_FX_HSI)
    }

    @Test(expected = IllegalArgumentException::class)
    fun fxRejectsColorIndex() {
        GcsyncFrame.fx(0x1F, addr, group, 21)
    }

    @Test(expected = IllegalArgumentException::class)
    fun fxColorRejectsWhiteIndex() {
        GcsyncFrame.fxColor(0x1F, addr, group, 9)
    }

    @Test
    fun frameFitsLegacyAdvertisingLimit() {
        // 3 字节 Flags + 1 长度 + 1 类型 + 2 厂商 ID + 16 负载 = 23 <= 31
        assertEquals(16, GcsyncFrame.FRAME_SIZE)
        assertEquals(23, 3 + 1 + 1 + 2 + GcsyncFrame.FRAME_SIZE)
    }
}
