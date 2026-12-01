package com.zerok.lighthub.map

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/**
 * 标注布局的纯算法层：点聚合与名称气泡避让。
 *
 * 刻意不依赖任何 Android 类型，这样阈值、聚合分组、碰撞优先级都能在 JVM 单测里锁定，
 * AMapEngine 只负责把屏幕/世界像素坐标喂进来并把结果画成 bitmap。
 * 对应 `docs/reference-app-pitravel-5.20.0.md` §2.3 / §2.4：
 * `CollectionClusterMarkerView`（密集聚合成带数字的圆点）与 `tab2/map/page/collision/`
 * （气泡碰撞避让）。只迁移设计思想，不复制对方实现。
 */

/** 聚合半径，单位是「世界像素」＝与 density 无关的逻辑像素：两点在屏幕上相距 <44dp 就合并。 */
const val CLUSTER_RADIUS_DP = 44f

/** 到达该比例尺后不再聚合，保证点开聚合气泡一定能把成员散开，不会卡在死循环里。 */
const val ZOOM_CLUSTER_MAX = 19f

/** 点击聚合点后放大多少级。 */
const val CLUSTER_ZOOM_STEP = 2f

/**
 * 一组渲染成一枚图钉的点位。单点也是一组（count=1），这样渲染层只有一条代码路径。
 *
 * @param id 单点用原始 id；聚合组用 `cluster:<组内最小 id>`，稳定且不会与业务 id 撞。
 * @param point 单点原坐标；聚合组取成员算术平均（组内点很近，误差可忽略）。
 */
data class MarkerGroup(
    val id: String,
    val point: GeoPoint,
    val members: List<MapMarker>,
) {
    val count: Int get() = members.size
    val isCluster: Boolean get() = members.size > 1

    /** 组里选中的点优先做代表，决定颜色与 zIndex；否则取第一个。 */
    val representative: MapMarker get() = members.firstOrNull { it.selected } ?: members.first()
}

/** 名称气泡（连同图钉）在屏幕上的占位框，物理像素。 */
data class LabelBox(
    val id: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val priority: Int,
)

/** 避让排序权重：选中点最高，其次星标 / 精选，草稿最低。 */
fun labelPriorityOf(marker: MapMarker): Int = when {
    marker.selected -> 100
    marker.kind == MarkerKind.STAR -> 3
    marker.kind == MarkerKind.CURATED -> 2
    marker.kind == MarkerKind.DRAFT -> 0
    else -> 1
}

/**
 * Web Mercator 世界像素坐标，只用来比较点与点的相对距离，不用于渲染或坐标转换。
 * 世界像素与屏幕物理像素差一个 density 倍数，两点同时缩放，所以用逻辑像素（dp）作半径即可。
 */
private fun worldXY(point: GeoPoint, zoom: Float): Pair<Double, Double> {
    val scale = 256.0 * 2.0.pow(zoom.toDouble())
    val lat = point.lat.coerceIn(-85.05112878, 85.05112878) * PI / 180.0
    val x = (point.lng + 180.0) / 360.0 * scale
    val y = (1.0 - ln(tan(lat) + 1.0 / cos(lat)) / PI) / 2.0 * scale
    return x to y
}

/**
 * 贪心式距离聚合：以未分组的第一个点为种子，把世界像素距离小于 [radiusWorldPx] 的点收进同组。
 *
 * 为什么不用网格聚类：固定网格会把恰好落在网格边界两侧的两个近点拆开，还得做九宫格合并，
 * 代码更长；本项目点位是用户手工标注的（几十个量级），O(n²) 完全够用。
 *
 * - **选中的点永远独立**，否则从列表点开某个点位时会被聚合掉、选中气泡消失；
 * - `zoom >= [ZOOM_CLUSTER_MAX]` 时完全不聚合，保证「点一下散开」有终点。
 */
fun clusterMarkers(
    markers: List<MapMarker>,
    zoom: Float,
    radiusWorldPx: Float,
): List<MarkerGroup> {
    if (markers.isEmpty()) return emptyList()
    if (zoom >= ZOOM_CLUSTER_MAX) {
        return markers.map { MarkerGroup(it.id, it.point, listOf(it)) }
    }

    val groups = ArrayList<MarkerGroup>(markers.size)
    // 选中点（含搜索结果）强制单独渲染，保证选中态与名称气泡不被吞掉。
    markers.filter { it.selected }.forEach { groups.add(MarkerGroup(it.id, it.point, listOf(it))) }

    val rest = markers.filterNot { it.selected }
    val points = rest.map { worldXY(it.point, zoom) }
    val used = BooleanArray(rest.size)
    val r2 = radiusWorldPx.toDouble() * radiusWorldPx.toDouble()
    for (i in rest.indices) {
        if (used[i]) continue
        used[i] = true
        val bucket = ArrayList<MapMarker>()
        bucket.add(rest[i])
        for (j in i + 1 until rest.size) {
            if (used[j]) continue
            val dx = points[i].first - points[j].first
            val dy = points[i].second - points[j].second
            if (dx * dx + dy * dy <= r2) {
                used[j] = true
                bucket.add(rest[j])
            }
        }
        var sumLat = 0.0
        var sumLng = 0.0
        bucket.forEach { sumLat += it.point.lat; sumLng += it.point.lng }
        val center = GeoPoint(sumLat / bucket.size, sumLng / bucket.size)
        val id = if (bucket.size > 1) {
            "cluster:" + bucket.map { it.id }.sorted().first()
        } else {
            bucket.first().id
        }
        groups.add(MarkerGroup(id, center, bucket))
    }
    return groups
}

/**
 * 名称气泡碰撞避让：按 [LabelBox.priority] 从高到低贪心保留，与已接受框相交的就抑制气泡
 * （回落成不带名称的圆点/emoji，图钉本身仍在）。同优先级按 id 排序，保证结果稳定可复现。
 *
 * 只对候选框做 [paddingPx] 外扩再比较，避免两两各扩一次导致间距翻倍。
 */
fun resolveLabelCollisions(boxes: List<LabelBox>, paddingPx: Float): Set<String> {
    if (boxes.isEmpty()) return emptySet()
    val accepted = ArrayList<LabelBox>(boxes.size)
    val visible = HashSet<String>()
    boxes.sortedWith(compareByDescending<LabelBox> { it.priority }.thenBy { it.id }).forEach { box ->
        val left = box.left - paddingPx
        val top = box.top - paddingPx
        val right = box.right + paddingPx
        val bottom = box.bottom + paddingPx
        if (accepted.none { left < it.right && right > it.left && top < it.bottom && bottom > it.top }) {
            accepted.add(box)
            visible.add(box.id)
        }
    }
    return visible
}
