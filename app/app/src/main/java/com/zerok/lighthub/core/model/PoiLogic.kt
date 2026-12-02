package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoPoint
import com.zerok.lighthub.map.GeoUtils
import com.zerok.lighthub.map.MapSearchResult

/** 地图 POI 候选 → 我的点位：判重与转换（纯函数，见 design §4.18）。 */
object PoiLogic {

    /** 同名且在此距离内视为同一地点（POI 坐标与手标坐标常差几十米）。 */
    const val SAME_NAME_METERS = 50.0

    /** 不论名字，近到这个距离也视为同一地点，避免叠点。 */
    const val SAME_SPOT_METERS = 5.0

    fun duplicateOf(spots: List<Spot>, place: MapSearchResult): Spot? {
        val name = place.name.trim()
        return spots
            .map { it to GeoUtils.distanceMeters(GeoPoint(it.lat, it.lng), place.point) }
            .filter { (spot, d) ->
                d < SAME_SPOT_METERS || (d < SAME_NAME_METERS && spot.name.trim().equals(name, ignoreCase = true))
            }
            .minByOrNull { it.second }
            ?.first
    }

    fun toSpot(place: MapSearchResult): Spot = Spot(
        name = place.name.trim(),
        lat = place.point.lat,
        lng = place.point.lng,
        address = place.address.trim(),
    )
}
