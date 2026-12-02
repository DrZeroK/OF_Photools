package com.zerok.lighthub.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkerLayoutTest {

    private val a = MapMarker("a", GeoPoint(39.9000, 116.4000), label = "A")
    private val b = MapMarker("b", GeoPoint(39.9010, 116.4010), label = "B")
    private val c = MapMarker("c", GeoPoint(39.9020, 116.4020), label = "C")

    // ---- 点聚合 ----------------------------------------------------------

    @Test
    fun closePointsMergeAtCityZoom() {
        val groups = clusterMarkers(listOf(a, b, c), 10f, CLUSTER_RADIUS_DP)
        assertEquals(1, groups.size)
        assertEquals(3, groups.single().count)
        assertTrue(groups.single().isCluster)
        assertEquals("cluster:a,b,c", groups.single().id)
    }

    @Test
    fun clusterDiameterIsBounded() {
        // 三个点等距 10px，半径 14px：p0-p1 可合，p0-p2 已超出直径，p2 必须独立。
        val degPerPx = 360.0 / (256.0 * 262144.0)
        fun onLine(i: Int) = MapMarker("p$i", GeoPoint(39.9, 116.4 + i * 10.0 * degPerPx), label = "P$i")
        val groups = clusterMarkers(listOf(onLine(0), onLine(1), onLine(2)), 18f, CLUSTER_RADIUS_DP)
        assertEquals(2, groups.size)
        val cluster = groups.single { it.isCluster }
        assertEquals("cluster:p0,p1", cluster.id)
        assertEquals(listOf("p0", "p1"), cluster.members.map { it.id }.sorted())
        assertTrue(groups.any { it.id == "p2" })
    }

    @Test
    fun clusterFindsNeighboursAcrossGridCellBoundary() {
        // 两点相距 0.2px，但恰好落在 x=14 的网格边界两侧，3x3 邻域必须能把它们合起来。
        val scale = 256.0 * 262144.0
        fun lngAt(worldX: Double) = worldX / scale * 360.0 - 180.0
        val left = MapMarker("g0", GeoPoint(0.0, lngAt(13.9)))
        val right = MapMarker("g1", GeoPoint(0.0, lngAt(14.1)))
        val groups = clusterMarkers(listOf(left, right), 18f, CLUSTER_RADIUS_DP)
        assertEquals(1, groups.size)
        assertEquals("cluster:g0,g1", groups.single().id)
    }

    @Test
    fun samePointsStaySeparateAtStreetZoom() {
        val groups = clusterMarkers(listOf(a, b, c), 18f, CLUSTER_RADIUS_DP)
        assertEquals(3, groups.size)
        assertTrue(groups.all { !it.isCluster })
        assertEquals(setOf("a", "b", "c"), groups.mapTo(HashSet()) { it.id })
    }

    @Test
    fun maxZoomNeverClusters() {
        // 到顶必须能散开，否则点聚合点会陷入「一直放大一直还是同一个聚合」的死循环。
        val groups = clusterMarkers(listOf(a, b, c), ZOOM_CLUSTER_MAX, 10_000f)
        assertEquals(3, groups.size)
    }

    @Test
    fun farPointsNeverCluster() {
        val far = MapMarker("far", GeoPoint(31.2, 121.5))
        val groups = clusterMarkers(listOf(a, b, far), 18f, CLUSTER_RADIUS_DP)
        assertEquals(3, groups.size)
    }

    @Test
    fun selectedMarkerIsNeverSwallowedByCluster() {
        val groups = clusterMarkers(listOf(a, b.copy(selected = true), c), 10f, CLUSTER_RADIUS_DP)
        assertEquals(2, groups.size)
        val selected = groups.single { it.id == "b" }
        assertEquals(1, selected.count)
        assertFalse(selected.isCluster)
        assertEquals(2, groups.single { it.isCluster }.count)
    }

    @Test
    fun clusterIsDeterministicAndKeepsInputOrderIndependence() {
        val x = clusterMarkers(listOf(a, b, c), 10f, CLUSTER_RADIUS_DP)
        val y = clusterMarkers(listOf(c, a, b), 10f, CLUSTER_RADIUS_DP)
        // 组 id 由成员 id 排序拼接，与输入顺序无关。
        assertEquals(x.map { it.id }, y.map { it.id })
        assertEquals(x.map { it.count }, y.map { it.count })
    }

    @Test
    fun emptyInputProducesNoGroups() {
        assertTrue(clusterMarkers(emptyList(), 10f, CLUSTER_RADIUS_DP).isEmpty())
    }

    @Test
    fun singlePointKeepsExactCoordinates() {
        val group = clusterMarkers(listOf(a), 16f, CLUSTER_RADIUS_DP).single()
        assertEquals(a.id, group.id)
        assertEquals(a.point, group.point)
    }

    // ---- 名称气泡避让 ------------------------------------------------------

    private fun box(id: String, left: Float, top: Float, right: Float, bottom: Float, priority: Int = 1) =
        LabelBox(id, left, top, right, bottom, priority)

    @Test
    fun overlappingBoxesKeepHigherPriority() {
        val visible = resolveLabelCollisions(
            listOf(box("low", 0f, 0f, 100f, 100f, 1), box("high", 50f, 50f, 150f, 150f, 100)),
            0f,
        )
        assertEquals(setOf("high"), visible)
    }

    @Test
    fun nonOverlappingBoxesAllVisible() {
        val visible = resolveLabelCollisions(
            listOf(box("one", 0f, 0f, 100f, 100f), box("two", 200f, 200f, 300f, 300f)),
            0f,
        )
        assertEquals(setOf("one", "two"), visible)
    }

    @Test
    fun viewportKeepsPartialLabelsAndNearbyObstacles() {
        val boxes = listOf(
            box("partly visible", -30f, 0f, 10f, 20f),
            box("obstacle in margin", 102f, 20f, 120f, 40f, 90),
            box("far right", 130f, 20f, 140f, 40f),
            box("far above", 20f, -80f, 40f, -30f),
        )
        assertEquals(
            listOf("partly visible", "obstacle in margin"),
            boxes.filter { it.intersectsViewport(100, 100, 16f) }.map { it.id },
        )
        assertTrue(boxes.last().intersectsViewport(0, 0, 16f))
    }

    @Test
    fun paddingSuppressesNearbyBoxes() {
        // 原始框相距 5px 不相交，外扩 10px 后相交 → 低优先级让位。
        val visible = resolveLabelCollisions(
            listOf(box("low", 0f, 0f, 100f, 100f, 1), box("high", 105f, 0f, 205f, 100f, 100)),
            10f,
        )
        assertEquals(setOf("high"), visible)
    }

    @Test
    fun equalPriorityFallsBackToStableIdOrder() {
        val visible = resolveLabelCollisions(
            listOf(box("z", 0f, 0f, 100f, 100f, 5), box("a", 20f, 20f, 120f, 120f, 5)),
            0f,
        )
        assertEquals(setOf("a"), visible)
    }

    @Test
    fun emptyBoxesProduceEmptyVisibleSet() {
        assertTrue(resolveLabelCollisions(emptyList(), 8f).isEmpty())
    }

    @Test
    fun clusterObstacleSuppressesNormalLabelButNotSelected() {
        // 聚合点本身不显示名称，但它的数字圆作为障碍框要挤掉普通气泡；
        // 选中点优先级更高，气泡必须保留（AMapEngine 里选中点 zIndex 也最高）。
        val obstacle = box("cluster:x", 0f, 0f, 44f, 44f, 90)
        val normal = box("normal", 10f, 10f, 110f, 60f, 1)
        val selected = box("selected", 10f, 10f, 110f, 60f, 100)
        assertEquals(setOf("cluster:x"), resolveLabelCollisions(listOf(obstacle, normal), 0f))
        assertEquals(setOf("selected"), resolveLabelCollisions(listOf(obstacle, selected), 0f))
    }

    @Test
    fun selectedMarkerHasHighestLabelPriority() {
        assertTrue(labelPriorityOf(a.copy(selected = true)) > labelPriorityOf(b.copy(kind = MarkerKind.STAR)))
        assertTrue(labelPriorityOf(b.copy(kind = MarkerKind.STAR)) > labelPriorityOf(c))
        assertTrue(labelPriorityOf(c) > labelPriorityOf(c.copy(kind = MarkerKind.DRAFT)))
    }
}
