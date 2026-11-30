package com.zerok.lighthub.driver.ltf

import com.zerok.lighthub.core.model.EffectType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LtfFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun lightFrameChecksum() {
        // sum = (0xAA + 0x01 + len2 + area0 + bri50) & 0xFF = 0xDF
        assertArrayEquals(hex(0xAA, 0x01, 0x02, 0x00, 0x32, 0xDF), LtfFrame.light(0, 50))
        assertArrayEquals(hex(0xAA, 0x01, 0x02, 0x00, 0x64, 0x11), LtfFrame.light(0, 100))
        assertArrayEquals(hex(0xAA, 0x01, 0x02, 0x01, 0x00, 0xAE), LtfFrame.light(1, 0))
    }

    @Test
    fun stateFrameLayout() {
        val snapshot = LtfFrame.Snapshot(
            mode = 1, modsub = 1, brightness = 50, kelvin = 5600,
            hue = 0, saturation = 0, flashmod = 0, tnum = 100, freq = 0,
        )
        assertArrayEquals(hex(1, 1, 50, 56, 0, 0, 0, 0, 100, 0), LtfFrame.stateFrame(snapshot))
        assertArrayEquals(hex(0, 1, 50, 56, 0, 0, 0, 0, 100, 0), LtfFrame.stateFrame(snapshot, mode = 0))
    }

    @Test
    fun zeroBrightnessSendsOffFrameWithNonZeroP() {
        val snapshot = LtfFrame.Snapshot(
            mode = 1, modsub = 1, brightness = 50, kelvin = 5600,
            hue = 0, saturation = 0, flashmod = 0, tnum = 100, freq = 0,
        )
        // 亮度归零 → mode=0(关灯)，P 保留非零值，避免 "开机 + P=0" 触发电源保护重启
        assertArrayEquals(
            hex(0, 1, 50, 56, 0, 0, 0, 0, 100, 0),
            LtfFrame.brightnessFrame(snapshot, 0, LtfFrame.MODE_CCT),
        )
        // 即使灯上报的 P=0，下发帧的 P 也必须兜底为 1
        assertArrayEquals(
            hex(0, 1, 1, 56, 0, 0, 0, 0, 100, 0),
            LtfFrame.brightnessFrame(snapshot.copy(brightness = 0), 0, LtfFrame.MODE_HSI),
        )
    }

    @Test
    fun positiveBrightnessRestoresOnModeWithNonZeroP() {
        val snapshot = LtfFrame.Snapshot(
            mode = 0, modsub = 1, brightness = 0, kelvin = 4300,
            hue = 0, saturation = 0, flashmod = 0, tnum = 100, freq = 0,
        )
        // 亮度 1% → P=1，并恢复最近一次开机模式（HSI）
        assertArrayEquals(
            hex(2, 1, 1, 43, 0, 0, 0, 0, 100, 0),
            LtfFrame.brightnessFrame(snapshot, 10, LtfFrame.MODE_HSI),
        )
        // 亮度 100% → P=100；无有效模式时回落到色温页
        assertArrayEquals(
            hex(1, 1, 100, 43, 0, 0, 0, 0, 100, 0),
            LtfFrame.brightnessFrame(snapshot, 1000, 0),
        )
    }

    @Test
    fun parseObservedLampFrame() {
        // captured from LTF_MWRGB: mode CCT, brightness 1%, 2700K
        val snapshot = LtfFrame.parse(hex(0x01, 0x01, 0x01, 0x1B, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00))!!
        assertEquals(1, snapshot.mode)
        assertEquals(1, snapshot.brightness)
        assertEquals(2700, snapshot.kelvin)
        assertNull(LtfFrame.parse(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun hueIsLittleEndian16Bit() {
        val snapshot = LtfFrame.parse(hex(2, 1, 80, 56, 0x2C, 0x01, 90, 0, 100, 0))!!
        assertEquals(300, snapshot.hue)
        assertEquals(90, snapshot.saturation)
        assertArrayEquals(hex(2, 1, 80, 56, 0x2C, 0x01, 90, 0, 100, 0), LtfFrame.stateFrame(snapshot))
    }

    @Test
    fun extraCommandChecksums() {
        // sum = (0xAA + cmd + len + data) & 0xFF
        assertArrayEquals(hex(0xAA, 0x09, 0x02, 0x00, 0x01, 0xB6), LtfFrame.rgbSwitch(0, 1))
        assertArrayEquals(hex(0xAA, 0x04, 0x04, 0x00, 0xFF, 0x00, 0x00, 0xB1), LtfFrame.palette(0, 255, 0, 0))
        assertArrayEquals(hex(0xAA, 0x0B, 0x01, 0x00, 0xB6), LtfFrame.open())
        assertArrayEquals(hex(0xAA, 0x0C, 0x01, 0x00, 0xB7), LtfFrame.close())
        assertArrayEquals(hex(0xAA, 0x02, 0x02, 0x00, 0x32, 0xE0), LtfFrame.speed(0, 50))
        assertArrayEquals(hex(0xAA, 0x07, 0x02, 0x00, 0x32, 0xE5), LtfFrame.mic(0, 50))
        assertArrayEquals(hex(0xAA, 0x08, 0x02, 0x00, 0x01, 0xB5), LtfFrame.deviceSwitch(0, 1))
    }

    @Test
    fun effectModsubMapping() {
        // 24-slot picker grid → modsub: Flash 1, Flash2 2, TV 3, Strobe1 12, Strobe2 13, Strobe3 14
        assertEquals(1, LtfFrame.effectModsub(EffectType.FLASH))
        assertEquals(2, LtfFrame.effectModsub(EffectType.FLASH_FAST))
        assertEquals(3, LtfFrame.effectModsub(EffectType.TV_SCREEN))
        assertEquals(12, LtfFrame.effectModsub(EffectType.STROBE_1))
        assertEquals(13, LtfFrame.effectModsub(EffectType.STROBE_2))
        assertEquals(14, LtfFrame.effectModsub(EffectType.STROBE_3))
        assertEquals(EffectType.STROBE_3, LtfFrame.effectFromModsub(14))
        assertNull(LtfFrame.effectFromModsub(6))
    }
}
