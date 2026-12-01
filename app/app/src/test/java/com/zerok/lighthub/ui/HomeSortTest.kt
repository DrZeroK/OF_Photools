package com.zerok.lighthub.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSortTest {
    private val items = listOf(
        SortInfo("影器 GC30", "INKEE", online = false, on = false),
        SortInfo("轻装时代 150W", "LTF", online = true, on = false),
        SortInfo("顶光", "amaran", online = true, on = true),
        SortInfo("白旗", "amaran", online = false, on = false),
    )

    private fun names(sort: DeviceSort) = items.sortedForHome(sort) { it }.map { it.name }

    @Test
    fun addedKeepsOrder() = assertEquals(items.map { it.name }, names(DeviceSort.ADDED))

    @Test
    fun nameUsesPinyin() = assertEquals(listOf("白旗", "顶光", "轻装时代 150W", "影器 GC30"), names(DeviceSort.NAME))

    @Test
    fun statusPutsOnlineAndOnFirst() =
        assertEquals(listOf("顶光", "轻装时代 150W", "白旗", "影器 GC30"), names(DeviceSort.STATUS))

    @Test
    fun brandGroupsThenName() =
        assertEquals(listOf("白旗", "顶光", "影器 GC30", "轻装时代 150W"), names(DeviceSort.BRAND))
}
