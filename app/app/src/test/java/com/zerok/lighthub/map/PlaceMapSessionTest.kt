package com.zerok.lighthub.map

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 会话缓存的关键规则是「多久之内的定位还能复用」。
 * 太久不复用会让从表单返回时白等一次 fix，太久仍复用则会拿着过期的位置画蓝点。
 */
class PlaceMapSessionTest {

    @After
    fun tearDown() {
        PlaceMapSession.fix = null
        PlaceMapSession.fixAt = 0L
        PlaceMapSession.camera = null
        PlaceMapSession.zoom = PlaceMapSession.DEFAULT_ZOOM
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
    fun recentFix_expiresAfterOneMinute() {
        val point = GeoPoint(39.9854, 116.3584)
        PlaceMapSession.saveFix(point, accuracy = 30f, addr = null)
        val staleAt = PlaceMapSession.fixAt + 60_001L
        assertNull(PlaceMapSession.recentFix(now = staleAt))
        // 边界：正好 60 秒还算新鲜
        assertEquals(point, PlaceMapSession.recentFix(now = PlaceMapSession.fixAt + 60_000L))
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
