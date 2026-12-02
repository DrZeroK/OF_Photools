package com.zerok.lighthub.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionLogicTest {

    private val collection = CollectionCatalog.seed().first()
    private val item = collection.places.first()

    @Test
    fun seedCollectionsAreUsableAndIdsAreGloballyUnique() {
        val all = CollectionCatalog.seed()
        assertEquals(2, all.size)
        assertTrue(all.all { it.places.isNotEmpty() })
        assertTrue(all.all { it.source == CollectionSource.SEED })
        assertTrue(all.all { it.visibility == CollectionVisibility.PRIVATE })
        val ids = all.flatMap { it.places }.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        // 种子点彼此拉开距离，批量收录时不会互相触发 20m 去重。
        val points = all.flatMap { it.places }
        for (i in points.indices) {
            for (j in i + 1 until points.size) {
                assertTrue(
                    "${points[i].id} 与 ${points[j].id} 太近",
                    com.zerok.lighthub.map.GeoUtils.distanceMeters(
                        com.zerok.lighthub.map.GeoPoint(points[i].lat, points[i].lng),
                        com.zerok.lighthub.map.GeoPoint(points[j].lat, points[j].lng),
                    ) > COLLECT_DUPLICATE_RADIUS_M,
                )
            }
        }
    }

    @Test
    fun collectCopiesTemplateIntoMySpot() {
        val outcome = CollectionLogic.collect(collection, item.id, emptyList(), now = 1234L)
        assertTrue(outcome is CollectOutcome.Collected)
        val spot = (outcome as CollectOutcome.Collected).spot
        assertEquals(item.id, spot.id)                 // 保留 id 才能幂等与取消收录
        assertEquals(SpotSource.MINE, spot.source)
        assertEquals(collection.id, spot.sourceCollectionId)
        assertEquals(item.name, spot.name)
        assertEquals(item.lat, spot.lat, 0.0)
        assertEquals(item.bestTime, spot.bestTime)
        assertEquals(item.facing, spot.facing)
        assertEquals(item.tags, spot.tags)
        assertEquals(item.icon, spot.icon)
        assertEquals(item.note, spot.note)
        assertEquals(1234L, spot.updatedAt)
        assertFalse(spot.star)                         // 私有状态不继承
        assertNull(spot.visitedAt)
    }

    @Test
    fun collectIsIdempotent() {
        val first = CollectionLogic.collect(collection, item.id, emptyList()) as CollectOutcome.Collected
        assertEquals(
            CollectOutcome.AlreadyCollected,
            CollectionLogic.collect(collection, item.id, listOf(first.spot)),
        )
    }

    @Test
    fun collectRejectsNearbyManualSpot() {
        val nearby = Spot(
            id = "manual", name = "我标过的机位",
            lat = item.lat, lng = item.lng + 0.00005,
        )
        val outcome = CollectionLogic.collect(collection, item.id, listOf(nearby))
        assertTrue(outcome is CollectOutcome.DuplicateNearby)
        assertEquals("我标过的机位", (outcome as CollectOutcome.DuplicateNearby).existingName)
    }

    @Test
    fun collectRejectsUnknownItemAndRespectsLimit() {
        assertEquals(CollectOutcome.ItemNotFound, CollectionLogic.collect(collection, "no-such-item", emptyList()))
        val full = listOf(
            Spot(id = "a", name = "A", lat = 0.0, lng = 0.0),
            Spot(id = "b", name = "B", lat = 1.0, lng = 1.0),
        )
        assertEquals(
            CollectOutcome.LimitReached,
            CollectionLogic.collect(collection, item.id, full, maxSpots = 1),
        )
    }

    @Test
    fun pendingAndCountTrackCollectedSpots() {
        assertEquals(collection.places.size, CollectionLogic.pending(collection, emptyList()).size)
        val first = CollectionLogic.collect(collection, item.id, emptyList()) as CollectOutcome.Collected
        val mine = listOf(first.spot)
        assertEquals(collection.places.size - 1, CollectionLogic.pending(collection, mine).size)
        assertEquals(1, CollectionLogic.collectedCount(collection.id, mine))
        assertEquals(0, CollectionLogic.collectedCount("another-collection", mine))
        assertTrue(CollectionLogic.isCollected(collection.id, item, mine))
        assertFalse(CollectionLogic.isCollected("another-collection", item, mine))
    }

    @Test
    fun collectAllAddsEveryItemOnceAndIsIdempotent() {
        val (next, summary) = CollectionLogic.collectAll(collection, emptyList(), now = 99L)
        assertEquals(collection.places.size, summary.added)
        assertEquals(0, summary.skipped)
        assertEquals(collection.places.size, next.size)
        assertTrue(next.all { it.source == SpotSource.MINE && it.sourceCollectionId == collection.id })

        val (_, second) = CollectionLogic.collectAll(collection, next, now = 100L)
        assertEquals(0, second.added)
        assertEquals(collection.places.size, second.skipped)
    }

    @Test
    fun collectAllSkipsItemsNearExistingManualSpots() {
        val nearby = Spot(id = "manual", name = "已有机位", lat = item.lat, lng = item.lng)
        val (next, summary) = CollectionLogic.collectAll(collection, listOf(nearby))
        assertEquals(collection.places.size - 1, summary.added)
        assertEquals(1, summary.skipped)
        assertEquals("manual", next.first().id)
    }

    @Test
    fun outcomesHaveReadableMessages() {
        val collected = CollectionLogic.collect(collection, item.id, emptyList())
        assertEquals("已收录「${item.name}」", collected.message(item.name))
        assertEquals("这条已在你的点位里", CollectOutcome.AlreadyCollected.message(item.name))
        assertEquals("附近有「旧点位」，不重复收录", CollectOutcome.DuplicateNearby("旧点位").message(item.name))
        assertEquals("合集里找不到这个地点", CollectOutcome.ItemNotFound.message(item.name))
        assertEquals("点位已达上限（2000）", CollectOutcome.LimitReached.message(item.name))
    }
}
