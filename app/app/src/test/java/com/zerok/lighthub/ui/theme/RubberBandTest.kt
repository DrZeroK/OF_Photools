package com.zerok.lighthub.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RubberBandTest {
    @Test
    fun followsLessTheFurtherItGoes() {
        val d = 1000f
        assertEquals(0f, rubberBand(0f, d), 0f)
        val small = rubberBand(100f, d)
        val large = rubberBand(1000f, d)
        assertTrue(small in 40f..100f)
        assertTrue(large < 1000f * 0.4f)
        assertTrue(rubberBand(1_000_000f, d) < d)
    }

    @Test
    fun keepsTheSign() {
        assertEquals(-rubberBand(300f, 800f), rubberBand(-300f, 800f), 0.001f)
    }
}
