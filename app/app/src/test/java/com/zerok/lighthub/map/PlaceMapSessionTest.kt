package com.zerok.lighthub.map

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceMapSessionTest {

    @After
    fun tearDown() {
        PlaceMapSession.fix = null
        PlaceMapSession.fixAt = 0L
        PlaceMapSession.camera = null
        PlaceMapSession.zoom = PlaceMapSession.DEFAULT_ZOOM
        PlaceMapSession.bearing = 0f
        PlaceMapSession.selectedId = null
    }

    @Test
    fun recentFix_isNullBeforeAnyFix() {
        assertNull(PlaceMapSession.recentFix())
    }

    @Test
    fun recentFix_isReturnedWithinOneMinute() {
        val point = GeoPoint(39.9854, 116.3584)
        PlaceMapSession.saveFix(point, accuracy = 30f, addr = "北京大学医学部")
        assertEquals(point, PlaceMapSession.recentFix())
        assertEquals(30f, PlaceMapSession.accuracyMeters, 0.01f)
        assertEquals("北京大学医学部", PlaceMapSession.address)
    }

    @Test
    fun recentFix_expiresForPinningButLastLocationRemains() {
        val point = GeoPoint(39.9854, 116.3584)
        PlaceMapSession.saveFix(point, accuracy = 30f, addr = null)
        val staleAt = PlaceMapSession.fixAt + 60_001L
        assertNull(PlaceMapSession.recentFix(now = staleAt))
        assertEquals(point, PlaceMapSession.fix)
        // 边界：正好 60 秒还算新鲜
        assertEquals(point, PlaceMapSession.recentFix(now = PlaceMapSession.fixAt + 60_000L))
    }

    @Test
    fun saveCamera_keepsCenterZoomAndBearingTogether() {
        val point = GeoPoint(39.9854, 116.3584)
        PlaceMapSession.saveCamera(point, zoom = 17f, bearing = 35f)
        assertEquals(point, PlaceMapSession.camera)
        assertEquals(17f, PlaceMapSession.zoom, 0.01f)
        assertEquals(35f, PlaceMapSession.bearing, 0.01f)
    }

    @Test
    fun saveFix_overwritesPreviousFix() {
        PlaceMapSession.saveFix(GeoPoint(1.0, 2.0), 10f, null)
        PlaceMapSession.saveFix(GeoPoint(3.0, 4.0), 5f, "x")
        assertEquals(GeoPoint(3.0, 4.0), PlaceMapSession.fix)
        assertEquals(5f, PlaceMapSession.accuracyMeters, 0.01f)
    }

    @Test
    fun defaultZoom_isStreetLevel() {
        assertEquals(16.5f, PlaceMapSession.DEFAULT_ZOOM, 0.01f)
    }
}
