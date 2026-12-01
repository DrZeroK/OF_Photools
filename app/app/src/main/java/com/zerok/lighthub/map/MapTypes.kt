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
    /** 自定义 emoji 图标；为空时画类型色圆点 */
    val icon: String? = null,
    /** 名称。只在街道级或选中时绘制成气泡（12sp 白描边、单行省略） */
    val label: String? = null,
)

/**
 * 标注的渲染档位。参考圆周旅迹 `RecommendMarker.hideBubbleZoomLevel` /
 * `littleBubbleZoomLevel`：用两个固定阈值表达「城市级只看点、街道级看名称」，
 * 不做逐点动态计算。选中的点由 AMapEngine 强制提到 NAME 档并放大，不受阈值限制。
 */
enum class MarkerLevel { DOT, ICON, NAME }

/** 低于该比例尺只画最小圆点（无 emoji、无名称），密集时不会糊成一片。 */
const val ZOOM_SHOW_ICON = 13f

/** 高于该比例尺才给未选中的点补名称气泡。 */
const val ZOOM_SHOW_LABEL = 15.5f

/** 纯函数，便于 JVM 单测锁定阈值边界。 */
fun markerLevelFor(zoom: Float): MarkerLevel = when {
    zoom >= ZOOM_SHOW_LABEL -> MarkerLevel.NAME
    zoom >= ZOOM_SHOW_ICON -> MarkerLevel.ICON
    else -> MarkerLevel.DOT
}
