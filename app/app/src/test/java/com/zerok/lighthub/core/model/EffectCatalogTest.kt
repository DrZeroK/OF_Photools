package com.zerok.lighthub.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 影器特效的灯型分界（2026-12-01 一加 12 官方 App 真机查看 + 空口抓包）：
 * 官方 FX 页共 16 个图标，资源名 lighting_effects_01..12 + 21..24；
 * 双色温 / 单色温灯只支持前 12 个（cmd A0），彩色灯才开放后 4 个（cmd B0）。
 */
class EffectCatalogTest {
    private fun device(brand: Brand, caps: Set<Capability>) = LightDevice(
        id = "test",
        name = "test",
        brand = brand,
        address = "",
        capabilities = caps,
    )

    @Test
    fun bicolorGcsyncOnlySupportsM1ToM12() {
        val effects = device(
            Brand.GCSYNC,
            setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS),
        ).availableEffects()
        assertEquals(12, effects.size)
        assertEquals(1, effects.first().gcsyncIndex)
        assertEquals(12, effects.last().gcsyncIndex)
        assertTrue("双色温灯不应出现彩色组", effects.none { it.colorOnly })
    }

    @Test
    fun rgbGcsyncSupportsAllSixteen() {
        val effects = device(
            Brand.GCSYNC,
            setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
        ).availableEffects()
        assertEquals(16, effects.size)
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 21, 22, 23, 24),
            effects.map { it.gcsyncIndex },
        )
        assertEquals(4, effects.count { it.colorOnly })
    }

    @Test
    fun otherBrandsKeepLegacyEffects() {
        val effects = device(
            Brand.LTF,
            setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS),
        ).availableEffects()
        assertEquals(EffectType.LEGACY, effects)
        assertTrue(effects.all { it.gcsyncIndex == null })
    }

    @Test
    fun effectGroupSizesAreLocked() {
        assertEquals(12, EffectType.GCSYNC_WHITE.size)
        assertEquals(4, EffectType.GCSYNC_COLOR.size)
        assertEquals(6, EffectType.LEGACY.size)
    }
}
