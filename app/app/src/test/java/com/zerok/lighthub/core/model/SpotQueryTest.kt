package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotQueryTest {

    private fun spot(
        id: String, kind: SpotKind = SpotKind.OTHER, time: String = "", star: Boolean = false,
        collection: String? = null, lat: Double = 39.90, updatedAt: Long = 0, name: String = id,
    ) = Spot(id = id, name = name, kind = kind, bestTime = time, star = star, sourceCollectionId = collection,
        lat = lat, lng = 116.40, updatedAt = updatedAt)

    private val park = spot("park", SpotKind.PARK, "日落前 30 分钟", star = true, lat = 39.91, updatedAt = 3)
    private val night = spot("night", SpotKind.NIGHT, "蓝调", collection = "seed", lat = 39.95, updatedAt = 1)
    private val city = spot("city", SpotKind.CITY, "随便什么时候", lat = 39.92, updatedAt = 2)
    private val blank = spot("blank", SpotKind.PARK, "", lat = 39.90, updatedAt = 2)
    private val all = listOf(park, night, city, blank)

    private fun ids(list: List<Spot>) = list.map { it.id }

    @Test
    fun emptyQuery_matchesEverything() {
        assertFalse(SpotQuery().active)
        assertEquals(all, all.filter(SpotQuery()::matches))
    }

    @Test
    fun dimensionsAreAnd_valuesWithinAreOr() {
        assertEquals(listOf("park", "night", "blank"), ids(all.filter(SpotQuery(kinds = setOf(SpotKind.PARK, SpotKind.NIGHT))::matches)))
        assertEquals(listOf("park"), ids(all.filter(SpotQuery(kinds = setOf(SpotKind.PARK, SpotKind.NIGHT), starOnly = true)::matches)))
        assertEquals(listOf("park", "night"), ids(all.filter(SpotQuery(times = setOf("日落前", "蓝调"))::matches)))
        assertEquals(listOf("night"), ids(all.filter(SpotQuery(origin = SpotOrigin.COLLECTION)::matches)))
        assertEquals(listOf("park", "blank"), ids(all.filter(SpotQuery(origin = SpotOrigin.MINE, kinds = setOf(SpotKind.PARK))::matches)))
        assertTrue(SpotQuery(origin = SpotOrigin.MINE).active)
    }

    @Test
    fun sortByDistance_withAndWithoutLocation() {
        val me = GeoPoint(39.90, 116.40)
        assertEquals(listOf("blank", "park", "city", "night"), ids(SpotSort.apply(all, SpotSort.DISTANCE, me)))
        // 没定位：按最近更新，同时间按名称
        assertEquals(listOf("park", "blank", "city", "night"), ids(SpotSort.apply(all, SpotSort.DISTANCE, null)))
    }

    @Test
    fun sortByKindTimeOrigin() {
        val me = GeoPoint(39.90, 116.40)
        // 类型按枚举顺序 CITY < PARK < NIGHT；同为公园时按距离
        assertEquals(listOf("city", "blank", "park", "night"), ids(SpotSort.apply(all, SpotSort.KIND, me)))
        // 时段：日落前 < 蓝调 < 自定义文字 < 未填
        assertEquals(listOf("park", "night", "city", "blank"), ids(SpotSort.apply(all, SpotSort.TIME, me)))
        // 来源：我标的在前，合集收录在后
        assertEquals("night", SpotSort.apply(all, SpotSort.ORIGIN, me).last().id)
    }

    @Test
    fun sortIsIndependentOfInputOrder() {
        val me = GeoPoint(39.90, 116.40)
        SpotSort.entries.forEach { sort ->
            assertEquals(sort.name, SpotSort.apply(all, sort, me), SpotSort.apply(all.reversed(), sort, me))
            assertEquals(sort.name, SpotSort.apply(all, sort, null), SpotSort.apply(all.shuffled(java.util.Random(7)), sort, null))
        }
    }
}
