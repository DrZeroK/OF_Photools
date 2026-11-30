package com.zerok.lighthub.core.model

import com.zerok.lighthub.driver.gcsync.GcsyncFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 影器 FX 页「每个特效只露它自己的那几个旋钮」的参数表。
 * 官方 App 的实测对应关系：
 * - 白光组 M1..M12 → 亮度 + 色温
 * - M21 HSI 循环 → 亮度 + 饱和度 + 色相
 * - M22 循环 / M24 心跳 → 亮度 + 速度
 * - M23 警车 → 亮度 + 类型（8 种配色）
 */
class FxParamTest {

    @Test
    fun whiteGroupExposesBrightnessAndKelvinOnly() {
        EffectType.GCSYNC_WHITE.forEach { effect ->
            assertEquals(effect.label, listOf(FxParam.BRIGHTNESS, FxParam.KELVIN), effect.fxParams())
        }
    }

    @Test
    fun colorGroupEachHasItsOwnParams() {
        assertEquals(
            listOf(FxParam.BRIGHTNESS, FxParam.SATURATION, FxParam.HUE),
            EffectType.GC_M21.fxParams(),
        )
        assertEquals(listOf(FxParam.BRIGHTNESS, FxParam.SPEED), EffectType.GC_M22.fxParams())
        assertEquals(listOf(FxParam.BRIGHTNESS, FxParam.POLICE_TYPE), EffectType.GC_M23.fxParams())
        assertEquals(listOf(FxParam.BRIGHTNESS, FxParam.SPEED), EffectType.GC_M24.fxParams())
    }

    @Test
    fun legacyBrandEffectsKeepBrightnessAndSpeed() {
        EffectType.LEGACY.forEach { effect ->
            assertFalse(effect.label, FxParam.KELVIN in effect.fxParams())
            assertEquals(effect.label, listOf(FxParam.BRIGHTNESS, FxParam.SPEED), effect.fxParams())
        }
    }

    @Test
    fun policeTypesMatchOfficialGrid() {
        assertEquals(8, POLICE_TYPES.size)
        assertEquals("R+B", POLICE_TYPES.first())
        assertEquals("R+Y+B", POLICE_TYPES.last())
    }

    @Test
    fun cctStepCoversFullRange() {
        assertEquals(0, GcsyncFrame.cctStep(2700))
        assertEquals(100, GcsyncFrame.cctStep(6500))
        assertEquals(50, GcsyncFrame.cctStep(2700 + 38 * 50), )
    }

    @Test
    fun policeFrameCarriesBrightnessAndType() {
        val addr = GcsyncFrame.addressFromHex("497001")
        val frame = GcsyncFrame.fxColor(0x20, addr, GcsyncFrame.GROUP_DEFAULT, 23, 20, 3)
        assertEquals(0xB0, frame[10].toInt() and 0xFF)
        assertEquals(0x03, frame[12].toInt() and 0xFF) // mode 03
        assertEquals(23, frame[13].toInt() and 0xFF)   // index
        assertEquals(20, frame[14].toInt() and 0xFF)   // 亮度
        assertEquals(3, frame[15].toInt() and 0xFF)    // 类型 B+W
        assertTrue(frame.size == 16)
    }
}
