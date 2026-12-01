package com.zerok.lighthub.core.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceCollectionTest {

    @Test
    fun jsonRoundTripKeepsEveryField() {
        val source = CollectionCatalog.seed().first()
        assertEquals(source, PlaceCollection.fromJson(source.toJson()))
    }

    @Test
    fun nullCoverStaysNullInsteadOfLiteralString() {
        val json = PlaceCollection(id = "c1", name = "无封面", cover = null).toJson()
        assertFalse(json.has("cover"))
        assertNull(PlaceCollection.fromJson(json).cover)

        val explicitNull = JSONObject()
            .put("id", "c2")
            .put("name", "显式 null")
            .put("cover", JSONObject.NULL)
        assertNull(PlaceCollection.fromJson(explicitNull).cover)
    }

    @Test
    fun missingFieldsFallBackToSafeDefaults() {
        val restored = PlaceCollection.fromJson(JSONObject().put("name", "老数据"))
        assertEquals("老数据", restored.name)
        assertEquals(CollectionVisibility.PRIVATE, restored.visibility)
        assertEquals(CollectionSource.MINE, restored.source)
        assertTrue(restored.places.isEmpty())
        assertTrue(restored.id.isNotBlank())
        assertTrue(restored.city.isEmpty())
    }

    @Test
    fun unknownEnumNamesFallBackToPrivateAndMine() {
        val restored = PlaceCollection.fromJson(
            JSONObject()
                .put("id", "c3")
                .put("name", "未知枚举")
                .put("visibility", "PUBLIC")
                .put("source", "SERVER"),
        )
        assertEquals(CollectionVisibility.PRIVATE, restored.visibility)
        assertEquals(CollectionSource.MINE, restored.source)
    }

    @Test
    fun malformedPlaceEntriesAreSkippedWithoutCrashing() {
        val valid = CollectionCatalog.seed().first().places.first().toJson()
        val restored = PlaceCollection.fromJson(
            JSONObject()
                .put("id", "c4")
                .put("name", "有脏数据")
                .put("places", JSONArray().put("not-an-object").put(valid)),
        )
        assertEquals(1, restored.places.size)
        assertEquals("seed-bj-sunset-1", restored.places.first().id)
    }

    @Test
    fun seedCollectionsSurviveJsonSerialization() {
        val all = CollectionCatalog.seed()
        val encoded = JSONArray().apply { all.forEach { put(it.toJson()) } }
        val decoded = (0 until encoded.length()).map { PlaceCollection.fromJson(encoded.getJSONObject(it)) }
        assertEquals(all, decoded)
    }
}
