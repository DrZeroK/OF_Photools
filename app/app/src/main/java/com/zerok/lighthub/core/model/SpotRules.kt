package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoPoint
import com.zerok.lighthub.map.GeoUtils

/** 建点 / 存点 / 对位 / 参考图清理的规则（纯函数，见 design §4.19）。 */
object SpotRules {

    /** 定位精度很好时也给一点余量：准星对到自己脚下通常差几米。 */
    private const val MIN_FIX_RADIUS_M = 10.0

    /** 重新对位挪动不超过这个距离，旧地址仍算数。 */
    private const val KEEP_ADDRESS_M = 50.0

    /** 最近一次定位结果；[accuracyMeters] 为定位精度。 */
    data class Fix(val point: GeoPoint, val accuracyMeters: Float, val address: String?)

    /**
     * 在 [point] 新建点位的草稿。点落在最近一次定位的精度范围内，说明人就站在机位上，
     * 带上定位精度与地址；否则是地图上挑的点，精度不适用，地址留给逆地理编码补。
     */
    fun draftAt(point: GeoPoint, fix: Fix?): Spot {
        val atFix = fix?.takeIf { GeoUtils.distanceMeters(point, it.point) <= maxOf(it.accuracyMeters.toDouble(), MIN_FIX_RADIUS_M) }
        return Spot(
            name = "",
            lat = point.lat,
            lng = point.lng,
            accuracyMeters = atFix?.accuracyMeters ?: 0f,
            address = atFix?.address?.trim().orEmpty(),
        )
    }

    /** 已有点位挪到 [point]：坐标、精度按 [draftAt] 重算，档案其它字段不动。 */
    fun repin(spot: Spot, point: GeoPoint, fix: Fix?): Spot {
        val draft = draftAt(point, fix)
        val moved = GeoUtils.distanceMeters(GeoPoint(spot.lat, spot.lng), point)
        return spot.copy(
            lat = point.lat,
            lng = point.lng,
            accuracyMeters = draft.accuracyMeters,
            address = draft.address.ifBlank { if (moved <= KEEP_ADDRESS_M) spot.address else "" },
        )
    }

    /** 写入或替换一个点位；新点位超过 [max] 时返回 null，调用方必须告诉用户没存上。 */
    fun upsert(list: List<Spot>, spot: Spot, max: Int, now: Long): List<Spot>? {
        if (list.none { it.id == spot.id } && list.size >= max) return null
        return list.filterNot { it.id == spot.id } + spot.copy(updatedAt = now)
    }

    /**
     * 编辑结束后该删的参考图文件：进页面时已有的 [original] 与本次导入的 [added]，
     * 去掉最终留下的 [kept]。保存时 kept = 最终列表；取消时 kept = original（只删本次导入的）。
     */
    fun orphanPhotos(original: List<String>, added: List<String>, kept: List<String>): List<String> =
        (original + added).distinct() - kept.toSet()
}
