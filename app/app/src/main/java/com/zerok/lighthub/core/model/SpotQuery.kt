package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoPoint
import com.zerok.lighthub.map.GeoUtils

/** 点位来源筛选：自己标的（含 POI 存点）还是从地点合集收录的。 */
enum class SpotOrigin(val label: String) { MINE("我标的"), COLLECTION("合集收录") }

/**
 * 点位筛选（见 design §4.20）。不同维度之间是「且」，同一维度多选是「或」；空集合 = 不限。
 */
data class SpotQuery(
    val starOnly: Boolean = false,
    val kinds: Set<SpotKind> = emptySet(),
    /** [SPOT_TIME_PRESETS] 里的时段；点位时段文字包含它即算命中（「日落前 30 分钟」命中「日落前」）。 */
    val times: Set<String> = emptySet(),
    val origin: SpotOrigin? = null,
) {
    val active: Boolean get() = starOnly || kinds.isNotEmpty() || times.isNotEmpty() || origin != null

    fun matches(spot: Spot): Boolean =
        (!starOnly || spot.star) &&
            (kinds.isEmpty() || spot.kind in kinds) &&
            (times.isEmpty() || times.any { spot.bestTime.contains(it) }) &&
            when (origin) {
                null -> true
                SpotOrigin.MINE -> spot.sourceCollectionId == null
                SpotOrigin.COLLECTION -> spot.sourceCollectionId != null
            }
}

enum class SpotSort(val label: String) {
    DISTANCE("距离"),
    RECENT("最近更新"),
    KIND("类型"),
    TIME("时段"),
    ORIGIN("来源");

    companion object {
        /**
         * 排序结果与输入顺序无关：主键相同再按距离（有定位时）、名称、id 依次比，
         * 列表不会因为一次收藏或重组而跳动。没有定位时「距离」退化为「最近更新」。
         */
        fun apply(spots: List<Spot>, sort: SpotSort, from: GeoPoint?): List<Spot> {
            val distance: (Spot) -> Double = { s -> from?.let { GeoUtils.distanceMeters(it, GeoPoint(s.lat, s.lng)) } ?: 0.0 }
            val primary: Comparator<Spot> = when (if (sort == DISTANCE && from == null) RECENT else sort) {
                DISTANCE -> compareBy(distance)
                RECENT -> compareByDescending { it.updatedAt }
                KIND -> compareBy { it.kind.ordinal }
                TIME -> compareBy(::timeRank)
                ORIGIN -> compareBy { if (it.sourceCollectionId == null) 0 else 1 }
            }
            return spots.sortedWith(primary.thenBy(distance).thenBy { it.name }.thenBy { it.id })
        }

        /** 按一天里的先后：预设时段按 [SPOT_TIME_PRESETS] 顺序，自定义文字其后，未填最后。 */
        private fun timeRank(spot: Spot): Int {
            if (spot.bestTime.isBlank()) return SPOT_TIME_PRESETS.size + 1
            val index = SPOT_TIME_PRESETS.indexOfFirst { spot.bestTime.contains(it) }
            return if (index >= 0) index else SPOT_TIME_PRESETS.size
        }
    }
}
