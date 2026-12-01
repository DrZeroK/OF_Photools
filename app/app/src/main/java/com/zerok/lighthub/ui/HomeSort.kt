package com.zerok.lighthub.ui

import java.text.Collator
import java.util.Locale

internal enum class DeviceSort(val label: String) {
    ADDED("自定义顺序"),
    NAME("按名称"),
    STATUS("按状态"),
    BRAND("按品牌"),
}

/** What the home list needs to order one device or group. */
internal data class SortInfo(val name: String, val brand: String, val online: Boolean, val on: Boolean)

/** Orders [this] by [sort]; ADDED keeps the given order. Sorts are stable, so ties keep added order. */
internal fun <T> List<T>.sortedForHome(sort: DeviceSort, info: (T) -> SortInfo): List<T> {
    if (sort == DeviceSort.ADDED || size < 2) return this
    val collator = Collator.getInstance(Locale.CHINA) // pinyin order for Chinese names
    val byName = compareBy<T, String>(collator) { info(it).name }
    return when (sort) {
        DeviceSort.ADDED -> this
        DeviceSort.NAME -> sortedWith(byName)
        DeviceSort.STATUS -> sortedWith(
            compareByDescending<T> { info(it).online }.thenByDescending { info(it).on }.then(byName),
        )
        DeviceSort.BRAND -> sortedWith(compareBy<T, String>(collator) { info(it).brand }.then(byName))
    }
}
