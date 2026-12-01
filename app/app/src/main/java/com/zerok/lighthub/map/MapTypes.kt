package com.zerok.lighthub.map

/** 一个坐标点。全项目统一 GCJ-02（火星坐标），与高德/腾讯底图一致。 */
data class GeoPoint(val lat: Double, val lng: Double)

data class MapSearchResult(val name: String, val address: String, val point: GeoPoint)

enum class LocationFollow { FREE, NORTH_UP, HEADING_UP }

/** 标记的语义类型，决定图标颜色与形状。 */
enum class MarkerKind {
    /** 我自己标注的点位 */
    MINE,

    /** 已收进「我的」但加了星标 */
    STAR,

    /** 内置精选点位 */
    CURATED,

    /** 正在标注、可拖动的临时点 */
    DRAFT,

    /** 影棚 · 白棚 */
    STUDIO_WHITE,

    /** 影棚 · 置景棚 */
    STUDIO_SET,
}

data class MapMarker(
    val id: String,
    val point: GeoPoint,
    val kind: MarkerKind = MarkerKind.MINE,
    val selected: Boolean = false,
    /** 数字角标，例如该点位累计拍摄次数 */
    val badge: String? = null,
)
