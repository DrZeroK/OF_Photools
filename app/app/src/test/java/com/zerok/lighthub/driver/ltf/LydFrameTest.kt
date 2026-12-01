package com.zerok.lighthub.driver.ltf

import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.LydAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MODE2 广播帧的黄金向量来自竞品「片场灯光台」1.0.20 / 1.0.22 的
 * `assets/lyd.js` 里的 `encode()`（用 Node 直接跑出来），并与 native
 * `validLydFrame`（正则 `0215faa5...` + `(major & 7) < 6` 校验）交叉核对。
 *
 * 两版 inkee.js 一致、lyd.js 一致，说明这是对方长期在用的稳定协议。
 * 改动帧结构时这些字节必须保持一致，否则等于悄悄改了协议。
 */
class LydFrameTest {
    /** 把竞品输出的 hex 字符串转成字节数组。 */
    private fun golden(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun assertGolden(hex: String, state: LydFrame.State, address: LydAddress) {
        val frame = LydFrame.encode(address, state)
        assertEquals("frame length", LydFrame.FRAME_SIZE, frame.size)
        assertArrayEquals(hex, golden(hex), frame)
        assertEquals(hex, LydFrame.hex(frame))
    }

    @Test
    fun cctMatchesReference() {
        // CCT CH12 A 5600K 100%
        assertGolden(
            "0215faa500001111abcd0123be890000000c0000700064",
            LydFrame.State(power = true, brightness = 100, mode = LydFrame.Mode.CCT, kelvin = 5600),
            LydAddress(12, 'A'),
        )
    }

    @Test
    fun cctOffForcesZeroIntensity() {
        // CCT CH12 A 2700K 0%(off)：关灯时 P 恒为 0，但色温仍编进 minor。
        assertGolden(
            "0215faa500001111abcd0123be890000000c0000360000",
            LydFrame.State(power = false, brightness = 0, mode = LydFrame.Mode.CCT, kelvin = 2700),
            LydAddress(12, 'A'),
        )
    }

    @Test
    fun cctChannel100GroupFMaxKelvin() {
        // CCT CH100 F 9900K 50%
        assertGolden(
            "0215faa500001111abcd0123be89000000640005c60032",
            LydFrame.State(power = true, brightness = 50, mode = LydFrame.Mode.CCT, kelvin = 9900),
            LydAddress(100, 'F'),
        )
    }

    @Test
    fun hsiMatchesReference() {
        // HSI CH3 C hue180 sat75 50% → major = 0x8000 + (75<<8) + 2 = 0xCB02
        assertGolden(
            "0215faa500001111abcd0123be8900000003cb0200b432",
            LydFrame.State(
                power = true, brightness = 50, mode = LydFrame.Mode.HSI,
                hue = 180, saturation = 75,
            ),
            LydAddress(3, 'C'),
        )
    }

    @Test
    fun fxMatchesReference() {
        // FX CH7 B lightning(effectId 1) 80% → major = 1*8 + 1 = 9
        assertGolden(
            "0215faa500001111abcd0123be89000000070009000050",
            LydFrame.State(
                power = true, brightness = 80, mode = LydFrame.Mode.FX,
                effect = EffectType.FLASH,
            ),
            LydAddress(7, 'B'),
        )
    }

    @Test
    fun fxStrobeMatchesReference() {
        // FX CH1 D strobe1(effectId 12) 100% → major = 12*8 + 3 = 99 = 0x63
        assertGolden(
            "0215faa500001111abcd0123be89000000010063000064",
            LydFrame.State(
                power = true, brightness = 100, mode = LydFrame.Mode.FX,
                effect = EffectType.STROBE_1,
            ),
            LydAddress(1, 'D'),
        )
    }

    @Test
    fun effectIdsMatchCompetitorGrid() {
        // 竞品 lyd.js 的 effects 数组下标+1；本项目 LtfFrame.effectModsub 恰好一一对应。
        assertEquals(1, LydFrame.effectId(EffectType.FLASH))
        assertEquals(2, LydFrame.effectId(EffectType.FLASH_FAST))
        assertEquals(3, LydFrame.effectId(EffectType.TV_SCREEN))
        assertEquals(12, LydFrame.effectId(EffectType.STROBE_1))
        assertEquals(13, LydFrame.effectId(EffectType.STROBE_2))
        assertEquals(14, LydFrame.effectId(EffectType.STROBE_3))
    }

    @Test
    fun majorLowThreeBitsAlwaysGroupIndex() {
        // native 用 (major & 7) >= 6 判非法：低 3 位必须恒为分组下标 0..5，
        // CCT / HSI / FX 三种模式都要满足。
        for (mode in LydFrame.Mode.entries) {
            for (g in LydFrame.GROUPS) {
                val frame = LydFrame.encode(
                    LydAddress(1, g),
                    LydFrame.State(
                        mode = mode, hue = 360, saturation = 100,
                        effect = EffectType.STROBE_3, power = true, brightness = 100,
                    ),
                )
                val major = ((frame[18].toInt() and 0xFF) shl 8) or (frame[19].toInt() and 0xFF)
                assertEquals("mode=$mode group=$g", LydFrame.GROUPS.indexOf(g), major and 7)
                assertTrue("mode=$mode group=$g major=$major", (major and 7) < 6)
            }
        }
    }

    @Test
    fun temperatureRoundsTo100KAndClamps() {
        assertEquals(2500, LydFrame.temperature(1000))
        assertEquals(2700, LydFrame.temperature(2700))
        assertEquals(5600, LydFrame.temperature(5649))
        assertEquals(5700, LydFrame.temperature(5650))
        assertEquals(9900, LydFrame.temperature(12000))
    }

    @Test(expected = IllegalArgumentException::class)
    fun channelOutOfRangeRejected() {
        LydAddress(101, 'A')
    }

    @Test(expected = IllegalArgumentException::class)
    fun groupOutOfRangeRejected() {
        LydAddress(1, 'G')
    }

    @Test
    fun addressLabelPadsChannel() {
        assertEquals("CH07-B", LydAddress(7, 'B').label)
        assertEquals("CH100-F", LydAddress(100, 'F').label)
    }
}
