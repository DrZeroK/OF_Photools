package com.zerok.lighthub.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WandPresetColorTest {
    @Test fun preservesHueAndSaturationOfStoredPreset() {
        for (color in listOf(WandPresetColor(338, 38), WandPresetColor(0, 0), WandPresetColor(359, 100))) {
            assertEquals(color, WandPresetColor.unpack(color.packed))
        }
        assertNull(WandPresetColor.unpack(-1))
        assertNull(WandPresetColor.unpack(360 * 101))
    }
}
