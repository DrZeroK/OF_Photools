package com.zerok.lighthub.map

/**
 * 地图页的跨页面会话状态。
 *
 * 进「标注点位」表单会整页替换地点页，`PlacesScreen` 被销毁、MapView 跟着 destroy，
 * 回来时是全新的一张图：高德默认相机停在北京 zoom 10，定位要重新等几秒。
 * 表现就是保存完点位，地图莫名缩到城市级、蓝点消失。
 *
 * 这里只存三样东西：最后一次相机位置、最后一次定位结果、当前选中的点位 id。
 * 进程内有效，不做持久化——重启后回到「等定位」是正常行为。
 */
object PlaceMapSession {

    var camera: GeoPoint? = null
    var zoom: Float = DEFAULT_ZOOM

    var fix: GeoPoint? = null
    var accuracyMeters: Float = 0f
    var address: String? = null
    var fixAt: Long = 0L

    /** 选中点位。表单保存后回填，避免回来时卡片丢了。 */
    var selectedId: String? = null

    const val DEFAULT_ZOOM = 16.5f

    /** 60 秒内的定位结果可以直接复用，不必重新等一次 fix。 */
    fun recentFix(now: Long = System.currentTimeMillis()): GeoPoint? =
        fix?.takeIf { now - fixAt in 0..60_000L }

    fun saveFix(point: GeoPoint, accuracy: Float, addr: String?) {
        fix = point
        accuracyMeters = accuracy
        address = addr
        fixAt = System.currentTimeMillis()
    }
}
