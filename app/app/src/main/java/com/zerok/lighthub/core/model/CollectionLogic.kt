package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoPoint
import com.zerok.lighthub.map.GeoUtils

/**
 * 收录去重半径（米）。同一机位在不同合集里可能差几米，也可能被用户手动标过一次；
 * 20m 约等于 GPS 精度量级，超过这个距离就当作两个机位。
 */
const val COLLECT_DUPLICATE_RADIUS_M = 20.0

/** 一次收录的结果。用 sealed 而不是 Boolean，UI 才能说清「为什么没成功」。 */
sealed interface CollectOutcome {
    data class Collected(val spot: Spot) : CollectOutcome
    /** 这条已经从该合集收录过了（幂等）。 */
    data object AlreadyCollected : CollectOutcome
    /** 附近已有一个点位，避免同一机位重复入库。 */
    data class DuplicateNearby(val existingName: String) : CollectOutcome
    data object ItemNotFound : CollectOutcome
    data object LimitReached : CollectOutcome
}

/** 批量收录的汇总，用于底部提示。 */
data class CollectSummary(val added: Int = 0, val skipped: Int = 0)

/**
 * 地点合集的收录逻辑，全部是无 Android 依赖的纯函数，方便 JVM 单测。
 *
 * 设计要点（对照 `reference-app-pitravel-5.20.0.md` §3、§4）：
 * - **复制而非引用**：收录后用户可改备注、参考图、收藏，不影响合集本身；
 * - **保留原 id**：合集与「我的点位」是两张表，id 空间隔离（种子点带 `seed-` 前缀，
 *   用户点是 UUID），保留 id 才能幂等地判断「已收录」并支持取消收录；
 * - **按坐标容差去重**：同一个机位不因为换了个合集就重复入库；
 * - **私有状态不继承**：`star / visitedAt` 属于「我」的状态，合集模板不带过来。
 */
object CollectionLogic {

    /** 合集里还没被收录的点，即「待规划池」。 */
    fun pending(collection: PlaceCollection, mySpots: List<Spot>): List<Spot> =
        collection.places.filterNot { item -> isCollected(collection.id, item, mySpots) }

    fun collectedCount(collectionId: String, mySpots: List<Spot>): Int =
        mySpots.count { it.sourceCollectionId == collectionId }

    fun isCollected(collectionId: String, item: Spot, mySpots: List<Spot>): Boolean =
        mySpots.any { it.id == item.id && it.sourceCollectionId == collectionId }

    /**
     * 把合集里的一条点复制成「我的点位」。
     * [mySpots] 传当前快照；批量收录时调用方应把上一次结果接着传进来，
     * 这样同一次批量里的点也会互相参与去重。
     */
    fun collect(
        collection: PlaceCollection,
        itemId: String,
        mySpots: List<Spot>,
        now: Long = System.currentTimeMillis(),
        maxSpots: Int = 2_000,
    ): CollectOutcome {
        val item = collection.places.firstOrNull { it.id == itemId } ?: return CollectOutcome.ItemNotFound
        if (isCollected(collection.id, item, mySpots)) return CollectOutcome.AlreadyCollected
        if (mySpots.size >= maxSpots) return CollectOutcome.LimitReached

        val nearby = mySpots.firstOrNull { existing ->
            GeoUtils.distanceMeters(
                GeoPoint(existing.lat, existing.lng),
                GeoPoint(item.lat, item.lng),
            ) <= COLLECT_DUPLICATE_RADIUS_M
        }
        if (nearby != null) {
            return CollectOutcome.DuplicateNearby(nearby.name.ifBlank { "未命名点位" })
        }
        return CollectOutcome.Collected(item.asCollectedFrom(collection.id, now))
    }

    /** 一次批量收录的完整计算，Repository 拿到 [next] 后只需写一次盘。 */
    fun collectAll(
        collection: PlaceCollection,
        mySpots: List<Spot>,
        now: Long = System.currentTimeMillis(),
        maxSpots: Int = 2_000,
    ): Pair<List<Spot>, CollectSummary> {
        var next = mySpots
        var added = 0
        var skipped = 0
        collection.places.forEach { item ->
            when (val outcome = collect(collection, item.id, next, now, maxSpots)) {
                is CollectOutcome.Collected -> {
                    next = next + outcome.spot
                    added++
                }
                else -> skipped++
            }
        }
        return next to CollectSummary(added, skipped)
    }
}

/** 从合集模板复制出一条属于「我的点位」的记录。 */
fun Spot.asCollectedFrom(collectionId: String, now: Long = System.currentTimeMillis()): Spot = copy(
    source = SpotSource.MINE,
    sourceCollectionId = collectionId,
    star = false,
    visitedAt = null,
    updatedAt = now,
)

/** 把收录结果翻成给用户看的一句话。 */
fun CollectOutcome.message(itemName: String): String = when (this) {
    is CollectOutcome.Collected -> "已收录「${itemName.ifBlank { "未命名点位" }}」"
    is CollectOutcome.AlreadyCollected -> "这条已在你的点位里"
    is CollectOutcome.DuplicateNearby -> "附近有「$existingName」，不重复收录"
    is CollectOutcome.ItemNotFound -> "合集里找不到这个地点"
    is CollectOutcome.LimitReached -> "点位已达上限（2000）"
}
