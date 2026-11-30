package com.zerok.lighthub.driver.nanlink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WandEffectSettingsTest {
    /** Defaults copied from assets/002006.json, in NanlinkEffect display order. */
    private val officialParameters = listOf(
        "0000 0168 64 08 02 01 03E8 32 28 32",
        "01 15E0 0000 0000 64 03E8 32 01",
        "01 15E0 0000 0000 64 28",
        "01 15E0 02 06 03 06 01",
        "04 02 32",
        "01 15E0 0000 0000 64 0258 003C 32 0028",
        "15E0 0000 32",
        "01 0A8C 0000 0000 64 0258 003C 32 0028 01",
        "07 09 03 32 0000 001E 003C 005A 0078 0096 64 64 64 64 64 64 64",
        "01 15E0 0000 0000 64 32 32",
        "07 09 03 32 32 15E0 0000 0258 0000 001E 003C 005A 0078 0096 64 64 64 64 64 64 64",
        "01 01 15E0 0000 0000 64 32 32",
    )

    private fun hex(value: String): ByteArray =
        value.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun defaultsReproduceOfficialParameterBlocks() {
        NanlinkEffect.entries.zip(officialParameters).forEach { (effect, parameters) ->
            assertArrayEquals(effect.label, hex(parameters), WandEffectSettings.defaults(effect).encode())
        }
    }

    @Test fun defaultFramesMatchPreviousFixedCommands() {
        val wand = NanlinkProtocol.fromUuid("00112233-4455-015d-0001-002006004000")
        NanlinkEffect.entries.forEach { effect ->
            // The old values() helper returned the effect payload; the command wraps it in
            // the 7-byte normal header. Compare the same payload built from the new model.
            val frame = NanlinkCmd.effect(1, 30, effect, wand)
            assertArrayEquals(
                "${effect.label} frame",
                effect.values(30),
                frame.copyOfRange(7, frame.size),
            )
        }
    }

    @Test fun editedSettingsChangeOnlyTheirOwnFields() {
        val hueLoop = HueLoop(listOf(20, 180), 60, 12, 3, 2)
        val encoded = hueLoop.encode()
        assertArrayEquals(
            hex("0014 00B4 3C 0C 03 02 03E8 32 28 32"),
            encoded,
        )
        val police = Police(1, 4, 75)
        assertArrayEquals(hex("01 04 4B"), police.encode())
        assertEquals(17, police.encode().size + 14)
    }
}
