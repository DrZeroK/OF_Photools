package com.zerok.lighthub.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WandColorPickerTest {
    @Test fun averagesCenterPixelsByColorChannel() {
        assertEquals(
            0xFF804020.toInt(),
            meanPreviewColor(intArrayOf(0xFF004040.toInt(), 0x00FF4000, 0x01814020)),
        )
    }
}
