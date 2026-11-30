package com.zerok.lighthub.driver.nanlink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class NanlinkCmdTest {
    private val wand = NanlinkProtocol.fromUuid("00112233-4455-015d-0001-002006004000")
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test fun readsChannelAndModelFromDeviceUuid() {
        assertEquals(NanlinkProtocol(349, 0, "002006", 1), wand)
    }

    @Test fun wandFastCommandsUseRawFeasyBytesAndModeSuffix() {
        assertArrayEquals(hex(7, 0x60, 1, 1, 0, 49, 2, 2), NanlinkCmd.brightness(7, 49, wand))
        assertArrayEquals(hex(0, 0x60, 1, 3, 0x10, 0xCC, 2, 2), NanlinkCmd.cct(8, 4300, wand))
    }

    @Test fun wandFullCctUsesChannelAndPackagedStandardMode() {
        assertArrayEquals(
            hex(0, 0x24, 0x01, 0x5D, 1, 1, 1, 0x0B, 0, 30, 2, 2, 1, 0x10, 0xCC, 0, 0, 1),
            NanlinkCmd.cctStandard(0, 30, 4300, wand),
        )
    }

    @Test fun legacyRawFastCommandContainsChannel() {
        assertArrayEquals(
            hex(1, 0x28, 1, 1, 0, 30, 0x01, 0x5D),
            NanlinkCmd.brightness(1, 30, wand.copy(version = 0, lightType = 1)),
        )
    }

    @Test fun matchesWandTintHsiAndFadeFrames() {
        assertArrayEquals(hex(1, 0x60, 1, 4, 0xFF, 0x6A, 2, 2), NanlinkCmd.tint(1, -150, wand))
        assertArrayEquals(
            hex(2, 0x24, 1, 0x5D, 1, 1, 1, 8, 0, 49, 3, 1, 1, 0x28, 41),
            NanlinkCmd.hsi(2, 49, 296, 41, wand),
        )
        assertArrayEquals(
            hex(3, 0x24, 1, 0x5D, 1, 1, 4, 1, 2, 0, 30, 0, 2),
            NanlinkCmd.fade(3, 30, 2, wand),
        )
    }

    @Test fun wandEffectsUsePackagedModesAndCorrectLengths() {
        val lengths = listOf(18, 17, 14, 13, 8, 20, 10, 21, 28, 15, 35, 16)
        NanlinkEffect.entries.zip(lengths).forEach { (effect, length) ->
            val frame = NanlinkCmd.effect(1, 30, effect, wand)
            assertEquals(length + 7, frame.size)
            assertEquals(length.toByte(), frame[7])
            assertEquals(30.toByte(), frame[9])
            assertEquals(7.toByte(), frame[10])
            assertEquals(effect.mode.toByte(), frame[11])
        }
        assertArrayEquals(
            hex(1, 0x24, 1, 0x5D, 1, 1, 1, 8, 0, 30, 7, 0x0A, 4, 2, 50),
            NanlinkCmd.effect(1, 30, NanlinkEffect.POLICE, wand),
        )
    }
}
