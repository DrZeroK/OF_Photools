package com.zerok.lighthub.core.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotTest {

    private val sample = Spot(
        name = "西岸灯塔机位",
        kind = SpotKind.SEASCAPE,
        icon = "🌅",
        lat = 30.24531,
        lng = 120.12345,
        accuracyMeters = 8f,
        address = "滨海大道尽头",
        tags = listOf("礁石", "逆光"),
        bestTime = "日落前",
        facing = 260,
        note = "退潮后走过去",
        photos = listOf("a.jpg", "b.jpg"),
        sceneId = "scene-1",
        star = true,
        visitedAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_100_000L,
    )

    @Test
    fun searchMatchesNameAddressAndTags() {
        assertTrue(sample.matchesSearch("灯塔"))
        assertTrue(sample.matchesSearch("滨海"))
        assertTrue(sample.matchesSearch("逆光"))
        assertTrue(sample.copy(tags = listOf("Studio")).matchesSearch("studio"))
        assertFalse(sample.matchesSearch("公园"))
    }

    @Test
    fun jsonRoundTripKeepsEveryField() {
        val restored = Spot.fromJson(sample.toJson())
        assertEquals(sample, restored)
    }

    @Test
    fun fromJson_toleratesMissingOptionalFields() {
        val minimal = JSONObject().put("name", "老数据").put("lat", 30.0).put("lng", 120.0)
        val spot = Spot.fromJson(minimal)
        assertEquals(SpotKind.OTHER, spot.kind)
        assertEquals(SpotSource.MINE, spot.source)
        assertNull(spot.icon)
        assertNull(spot.facing)
        assertNull(spot.sceneId)
        assertNull(spot.visitedAt)
        assertTrue(spot.photos.isEmpty())
        assertTrue(spot.id.isNotBlank())
    }

    @Test
    fun fromJson_readsExplicitNullFacingAsNull() {
        val json = JSONObject()
            .put("name", "x")
            .put("lat", 1.0)
            .put("lng", 2.0)
            .put("facing", JSONObject.NULL)
            .put("sceneId", "")
        val spot = Spot.fromJson(json)
        assertNull(spot.facing)
        assertNull(spot.sceneId)
    }

    @Test
    fun fromJson_treatsJsonNullSceneIdAsAbsent() {
        // optString 对 JSON null 会返回字面量 "null"，不能当成有效场景 id。
        val json = JSONObject()
            .put("name", "x")
            .put("lat", 1.0)
            .put("lng", 2.0)
            .put("sceneId", JSONObject.NULL)
        assertNull(Spot.fromJson(json).sceneId)
    }

    @Test
    fun icon_survivesJsonRoundTrip() {
        assertEquals("📷", Spot.fromJson(sample.copy(icon = "📷").toJson()).icon)
        assertNull(Spot.fromJson(sample.copy(icon = null).toJson()).icon)
    }

    @Test
    fun fromJson_treatsNullAndBlankIconAsAbsent() {
        assertNull(Spot.fromJson(JSONObject().put("icon", JSONObject.NULL)).icon)
        assertNull(Spot.fromJson(JSONObject().put("icon", "   ")).icon)
    }

    @Test
    fun sourceCollectionId_survivesJsonRoundTrip() {
        val collected = sample.copy(sourceCollectionId = "seed-bj-sunset")
        assertEquals("seed-bj-sunset", Spot.fromJson(collected.toJson()).sourceCollectionId)
        assertNull(Spot.fromJson(sample.toJson()).sourceCollectionId)
    }

    @Test
    fun fromJson_treatsNullAndBlankSourceCollectionIdAsAbsent() {
        assertNull(Spot.fromJson(JSONObject().put("sourceCollectionId", JSONObject.NULL)).sourceCollectionId)
        assertNull(Spot.fromJson(JSONObject().put("sourceCollectionId", "   ")).sourceCollectionId)
    }

    @Test
    fun parseTags_splitsOnMixedSeparatorsAndDeduplicates() {
        val tags = Spot.parseTags("礁石，逆光 需徒步、礁石 / 长焦")
        assertEquals(listOf("礁石", "逆光", "需徒步", "长焦"), tags)
    }

    @Test
    fun parseTags_capsAtEightAndDropsBlanks() {
        val tags = Spot.parseTags("  a b c d e f g h i j  ")
        assertEquals(8, tags.size)
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g", "h"), tags)
        assertTrue(Spot.parseTags("   ").isEmpty())
    }

    @Test
    fun spotKind_fromNameFallsBackToOther() {
        assertEquals(SpotKind.NIGHT, SpotKind.fromName("NIGHT"))
        assertEquals(SpotKind.OTHER, SpotKind.fromName("SOMETHING_NEW"))
        assertEquals(SpotKind.OTHER, SpotKind.fromName(null))
    }
}
