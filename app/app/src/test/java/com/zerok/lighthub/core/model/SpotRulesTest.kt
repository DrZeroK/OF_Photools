package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SpotRulesTest {

    // 0.0001° 纬度 ≈ 11 m
    private val here = GeoPoint(39.9250, 116.3960)
    private fun north(meters11: Int) = GeoPoint(here.lat + 0.0001 * meters11, here.lng)
    private val fix = SpotRules.Fix(here, accuracyMeters = 25f, address = " 景山前街 ")

    @Test
    fun draftAt_onMyFix_keepsAccuracyAndAddress() {
        val spot = SpotRules.draftAt(north(1), fix) // ~11 m，在 25 m 精度内
        assertEquals(25f, spot.accuracyMeters, 0f)
        assertEquals("景山前街", spot.address)
        assertEquals(north(1).lat, spot.lat, 0.0)
    }

    @Test
    fun draftAt_awayFromFix_orWithoutFix_leavesThemEmpty() {
        val far = SpotRules.draftAt(north(5), fix) // ~55 m
        assertEquals(0f, far.accuracyMeters, 0f)
        assertEquals("", far.address)
        assertEquals("", SpotRules.draftAt(here, null).address)
    }

    @Test
    fun draftAt_veryPreciseFix_stillAllowsTenMetres() {
        val precise = fix.copy(accuracyMeters = 3f)
        assertEquals(3f, SpotRules.draftAt(GeoPoint(here.lat + 0.00008, here.lng), precise).accuracyMeters, 0f) // ~9 m
    }

    @Test
    fun repin_movesCoordinatesKeepsArchive() {
        val spot = Spot(id = "s", name = "观妙亭", lat = here.lat, lng = here.lng, accuracyMeters = 60f,
            address = "旧地址", tags = listOf("逆光"), note = "早点去", photos = listOf("a.jpg"), facing = 200)
        val nearMove = SpotRules.repin(spot, north(2), fix = null) // ~22 m
        assertEquals(north(2).lat, nearMove.lat, 0.0)
        assertEquals(0f, nearMove.accuracyMeters, 0f) // 地图上挑的点，原 60 m 精度不再适用
        assertEquals("旧地址", nearMove.address)
        assertEquals(listOf("逆光"), nearMove.tags)
        assertEquals("早点去", nearMove.note)
        assertEquals(listOf("a.jpg"), nearMove.photos)
        assertEquals(200, nearMove.facing)
        assertEquals("s", nearMove.id)

        assertEquals("", SpotRules.repin(spot, north(10), fix = null).address) // ~111 m，旧地址作废
        val onFix = SpotRules.repin(spot.copy(lat = 40.0), here, fix)
        assertEquals("景山前街", onFix.address)
        assertEquals(25f, onFix.accuracyMeters, 0f)
    }

    @Test
    fun upsert_rejectsNewSpotAtLimit_butAllowsUpdates() {
        val list = listOf(Spot(id = "a", name = "A", lat = 0.0, lng = 0.0), Spot(id = "b", name = "B", lat = 0.0, lng = 0.0))
        assertNull(SpotRules.upsert(list, Spot(id = "c", name = "C", lat = 0.0, lng = 0.0), max = 2, now = 9))
        val updated = SpotRules.upsert(list, list[0].copy(name = "A2"), max = 2, now = 9)
        assertNotNull(updated)
        assertEquals(listOf("b", "a"), updated!!.map { it.id })
        assertEquals("A2", updated.last().name)
        assertEquals(9L, updated.last().updatedAt)
        assertEquals(3, SpotRules.upsert(list, Spot(id = "c", name = "C", lat = 0.0, lng = 0.0), max = 3, now = 9)!!.size)
    }

    @Test
    fun orphanPhotos_saveDeletesRemovedAndUnused_cancelDeletesOnlyNewImports() {
        val original = listOf("old1.jpg", "old2.jpg")
        val added = listOf("new1.jpg", "new2.jpg")
        // 保存：删了 old1，留了 new1
        assertEquals(listOf("old1.jpg", "new2.jpg"),
            SpotRules.orphanPhotos(original, added, kept = listOf("old2.jpg", "new1.jpg")))
        // 取消：原图一张都不能删，只清本次导入
        assertEquals(added, SpotRules.orphanPhotos(original, added, kept = original))
        assertEquals(emptyList<String>(), SpotRules.orphanPhotos(original, emptyList(), kept = original))
    }
}
