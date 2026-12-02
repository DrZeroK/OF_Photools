package com.zerok.lighthub.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class BoxBlurTest {
    private fun grey(level: Int) = (0xff shl 24) or (level shl 16) or (level shl 8) or level

    @Test
    fun spreadsASinglePointEvenlyAndKeepsPixelsOpaque() {
        val pixels = IntArray(25) { grey(0) }.also { it[12] = grey(225) }
        boxBlur(pixels, 5, 5, radius = 1)
        // 3×3 box: the centre's 225 is shared by its nine neighbours.
        for (y in 1..3) for (x in 1..3) assertEquals(grey(25), pixels[y * 5 + x])
        assertEquals(grey(0), pixels[0])
        pixels.forEach { assertEquals(0xff, it ushr 24) }
    }

    @Test
    fun leavesAFlatColourUnchanged() {
        val pixels = IntArray(12) { grey(90) }
        boxBlur(pixels, 4, 3, radius = 2)
        pixels.forEach { assertEquals(grey(90), it) }
    }
}
