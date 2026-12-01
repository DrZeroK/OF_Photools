package com.zerok.lighthub.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoUtilsTest {

    @Test
    fun wgs84ToGcj02_matchesKnownBeijingOffset() {
        // 天安门 WGS-84 → GCJ-02 的偏移量在千米以内、百毫度左右。
        val wgs = GeoPoint(39.90878, 116.39139)
        val gcj = GeoUtils.wgs84ToGcj02(wgs)
        assertTrue("lat 应该向东北偏移", gcj.lat > wgs.lat)
        assertTrue("lng 应该向东北偏移", gcj.lng > wgs.lng)
        assertEquals(39.9100, gcj.lat, 0.0015)
        assertEquals(116.3976, gcj.lng, 0.0020)
    }

    @Test
    fun wgs84ToGcj02_leavesOverseasCoordinatesAlone() {
        val tokyo = GeoPoint(35.6812, 139.7671)
        assertEquals(tokyo, GeoUtils.wgs84ToGcj02(tokyo))
        assertTrue(GeoUtils.outOfChina(tokyo.lat, tokyo.lng))
        assertTrue(!GeoUtils.outOfChina(39.9, 116.4))
    }

    @Test
    fun distanceMeters_oneHundredthDegreeOfLatitudeIsAbout1111m() {
        val a = GeoPoint(39.9000, 116.4000)
        val b = GeoPoint(39.9100, 116.4000)
        assertEquals(1111.0, GeoUtils.distanceMeters(a, b), 15.0)
    }

    @Test
    fun distanceMeters_isSymmetricAndZeroForSamePoint() {
        val a = GeoPoint(39.9, 116.4)
        val b = GeoPoint(31.2, 121.5)
        assertEquals(0.0, GeoUtils.distanceMeters(a, a), 0.001)
        assertEquals(GeoUtils.distanceMeters(a, b), GeoUtils.distanceMeters(b, a), 0.001)
    }

    @Test
    fun bearingDegrees_cardinalDirections() {
        val origin = GeoPoint(39.9, 116.4)
        assertEquals(0f, GeoUtils.bearingDegrees(origin, GeoPoint(40.0, 116.4)), 0.5f)
        assertEquals(90f, GeoUtils.bearingDegrees(origin, GeoPoint(39.9, 116.5)), 0.5f)
        assertEquals(180f, GeoUtils.bearingDegrees(origin, GeoPoint(39.8, 116.4)), 0.5f)
        assertEquals(270f, GeoUtils.bearingDegrees(origin, GeoPoint(39.9, 116.3)), 0.5f)
    }

    @Test
    fun compassLabel_wrapsAroundAndHandlesNull() {
        assertEquals("未标注", GeoUtils.compassLabel(null))
        assertEquals("北", GeoUtils.compassLabel(0))
        assertEquals("北", GeoUtils.compassLabel(359))
        assertEquals("东", GeoUtils.compassLabel(90))
        assertEquals("南", GeoUtils.compassLabel(180))
        assertEquals("西南", GeoUtils.compassLabel(225))
        assertEquals("北", GeoUtils.compassLabel(720))
    }

    @Test
    fun lightDirectionLabel_classifiesAgainstSunAzimuth() {
        assertEquals("顺光", GeoUtils.lightDirectionLabel(250, 248f))
        assertEquals("侧光", GeoUtils.lightDirectionLabel(270, 200f))
        assertEquals("逆光", GeoUtils.lightDirectionLabel(70, 250f))
        assertEquals(null, GeoUtils.lightDirectionLabel(null, 250f))
    }

    @Test
    fun formatDistance_switchesUnitsAtOneKilometre() {
        assertEquals("850 m", GeoUtils.formatDistance(850.4))
        assertEquals("1.2 km", GeoUtils.formatDistance(1234.0))
        assertEquals("32 km", GeoUtils.formatDistance(32_000.0))
    }
}
