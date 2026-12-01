package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoPoint
import com.zerok.lighthub.map.MapSearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PoiLogicTest {

    // 0.0001° 纬度 ≈ 11 m
    private val park = Spot(id = "a", name = "景山公园", lat = 39.9250, lng = 116.3960)

    private fun poi(name: String, dLat: Double) = MapSearchResult(name, " 景山前街44号 ", GeoPoint(39.9250 + dLat, 116.3960))

    @Test
    fun sameNameNearby_isDuplicate() {
        assertEquals(park, PoiLogic.duplicateOf(listOf(park), poi(" 景山公园 ", 0.0003))) // ~33 m
    }

    @Test
    fun sameNameFarAway_isNotDuplicate() {
        assertNull(PoiLogic.duplicateOf(listOf(park), poi("景山公园", 0.0010))) // ~111 m
    }

    @Test
    fun differentNameOnTopOfSpot_isDuplicate_otherwiseNot() {
        assertEquals(park, PoiLogic.duplicateOf(listOf(park), poi("景山公园万春亭", 0.00002))) // ~2 m
        assertNull(PoiLogic.duplicateOf(listOf(park), poi("景山公园万春亭", 0.0002))) // ~22 m
    }

    @Test
    fun picksClosestOfSeveralMatches() {
        val near = park.copy(id = "b", lat = 39.92502)
        assertEquals("b", PoiLogic.duplicateOf(listOf(park, near), poi("景山公园", 0.00002))?.id)
    }

    @Test
    fun toSpot_keepsGcjCoordinatesAndTrims() {
        val spot = PoiLogic.toSpot(poi(" 景山公园 ", 0.0))
        assertEquals("景山公园", spot.name)
        assertEquals("景山前街44号", spot.address)
        assertEquals(39.9250, spot.lat, 0.0)
        assertEquals(116.3960, spot.lng, 0.0)
        assertEquals(SpotSource.MINE, spot.source)
        assertNull(spot.sourceCollectionId)
    }
}
