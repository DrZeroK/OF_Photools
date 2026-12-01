package com.zerok.lighthub.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkerLevelTest {

    @Test
    fun belowFirstThreshold_onlyDots() {
        assertEquals(MarkerLevel.DOT, markerLevelFor(0f))
        assertEquals(MarkerLevel.DOT, markerLevelFor(12.9f))
    }

    @Test
    fun betweenThresholds_iconsOnly() {
        assertEquals(MarkerLevel.ICON, markerLevelFor(ZOOM_SHOW_ICON))
        assertEquals(MarkerLevel.ICON, markerLevelFor(15.4f))
    }

    @Test
    fun aboveSecondThreshold_names() {
        assertEquals(MarkerLevel.NAME, markerLevelFor(ZOOM_SHOW_LABEL))
        assertEquals(MarkerLevel.NAME, markerLevelFor(20f))
    }

    @Test
    fun defaultStreetZoomAlreadyShowsNames() {
        // 默认相机是 16f（街道视角），阈值不能设到默认视角之上，否则进地图看不到名称。
        assertEquals(MarkerLevel.NAME, markerLevelFor(16f))
    }

    @Test
    fun thresholdsAreOrdered() {
        assertTrue(ZOOM_SHOW_ICON < ZOOM_SHOW_LABEL)
    }
}
