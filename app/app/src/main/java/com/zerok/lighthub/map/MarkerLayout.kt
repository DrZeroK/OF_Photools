package com.zerok.lighthub.map

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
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

/**
 * 聚合半径，单位 dp。圆周旅迹 `CollectionClusterConfig` 的 `thresholdPx = 14dp`
 * （`tm/e.java` 的 `h.a(1, 14)`）；调用侧乘 `density` 换成世界像素。
 */
const val CLUSTER_RADIUS_DP = 14f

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
) {
    fun intersectsViewport(widthPx: Int, heightPx: Int, marginPx: Float): Boolean =
        widthPx <= 0 || heightPx <= 0 ||
            (right >= -marginPx && bottom >= -marginPx &&
                left <= widthPx + marginPx && top <= heightPx + marginPx)
}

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
 * 直径约束聚合（对齐圆周旅迹 `CollectionClusterCalculator`）：
 *
 * - 世界像素用 Web Mercator 投影，grid cell = 半径，只查 3x3 邻域；
 * - union-find 合并前检查两个分量所有交叉对距离都 < 半径，保证簇直径有界，
 *   不会因为链式相邻把一长串点并成巨簇；
 * - 选中点永远独立；
 * - 聚合 id = `cluster:` + 成员 id 排序后逗号拼接，成员不变则 id 稳定。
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

    val selected = markers.filter { it.selected }
        .map { MarkerGroup(it.id, it.point, listOf(it)) }
    val rest = markers.filterNot { it.selected }
    if (rest.isEmpty()) return selected.sortedBy { it.id }

    val points = rest.map { worldXY(it.point, zoom) }
    val n = rest.size
    val radius = radiusWorldPx.coerceAtLeast(1e-3f)
    val r2 = radius.toDouble() * radius.toDouble()

    val parent = IntArray(n) { it }
    val rank = IntArray(n)
    val members = Array(n) { mutableListOf(it) }

    fun find(x: Int): Int {
        var root = x
        while (parent[root] != root) {
            parent[root] = parent[parent[root]]
            root = parent[root]
        }
        return root
    }

    fun union(a: Int, b: Int) {
        val ra = find(a)
        val rb = find(b)
        if (ra == rb) return
        if (rank[ra] < rank[rb]) {
            parent[ra] = rb
            members[rb].addAll(members[ra])
            members[ra].clear()
        } else {
            parent[rb] = ra
            members[ra].addAll(members[rb])
            members[rb].clear()
            if (rank[ra] == rank[rb]) rank[ra]++
        }
    }

    fun dist2(a: Int, b: Int): Double {
        val dx = points[a].first - points[b].first
        val dy = points[a].second - points[b].second
        return dx * dx + dy * dy
    }

    fun cellKey(cx: Int, cy: Int): Long =
        (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

    val cells = HashMap<Long, MutableList<Int>>()
    for (i in 0 until n) {
        val (x, y) = points[i]
        val cx = floor(x / radius).toInt()
        val cy = floor(y / radius).toInt()
        for (dx in -1..1) {
            for (dy in -1..1) {
                cells[cellKey(cx + dx, cy + dy)]?.forEach { j ->
                    if (find(i) == find(j) || dist2(i, j) >= r2) return@forEach
                    val ri = find(i)
                    val rj = find(j)
                    val mergeable = members[ri].all { a ->
                        members[rj].all { b -> dist2(a, b) < r2 }
                    }
                    if (mergeable) union(ri, rj)
                }
            }
        }
        cells.getOrPut(cellKey(cx, cy)) { ArrayList() }.add(i)
    }

    val restGroups = (0 until n).filter { find(it) == it }.map { root ->
        val groupMembers = members[root].map { rest[it] }
        if (groupMembers.size == 1) {
            val marker = groupMembers.single()
            MarkerGroup(marker.id, marker.point, listOf(marker))
        } else {
            val center = GeoPoint(
                groupMembers.sumOf { it.point.lat } / groupMembers.size,
                groupMembers.sumOf { it.point.lng } / groupMembers.size,
            )
            val id = groupMembers.map { it.id }.sorted().joinToString(",", prefix = "cluster:")
            MarkerGroup(id, center, groupMembers)
        }
    }
    return (selected + restGroups).sortedBy { it.id }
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
