package com.zerok.lighthub.map

import android.view.ViewGroup

/**
 * 地图渲染的唯一入口。上层 Compose 只依赖这个接口，
 * 换供应商（腾讯 / 百度 / 天地图）时只需要再写一个实现。
 */
interface MapEngine {

    /** 没有可用 key 时为 false，界面改用降级展示而不是黑屏。 */
    val available: Boolean

    fun setDarkAppearance(dark: Boolean) = Unit
    fun onLoaded(handler: () -> Unit) = Unit

    fun attach(container: ViewGroup, prewarm: Boolean = false)

    fun resume()
    fun pause()
    fun destroy()

    /** 页面是否在前台可见。 */
    fun setVisible(visible: Boolean) = Unit

    fun moveCamera(target: GeoPoint, zoom: Float = 16f, animate: Boolean = true, northUp: Boolean = false)
    fun resetNorth() = Unit
    fun followLocation(mode: LocationFollow) = Unit
    /** 单次定位，结果经 [onLocationChanged] 回调。不会持续刷新。 */
    fun requestLocation() = Unit
    /** 定位点击的视野切换：当前小范围切到 zoom 13 大范围，当前大范围切到 zoom 16 小范围。 */
    fun focusLocation(point: GeoPoint) = Unit
    fun onLocationChanged(handler: (LocationFix) -> Unit) = Unit
    fun onBearingChanged(handler: (Float) -> Unit) = Unit
    fun onMapGesture(handler: () -> Unit) = Unit
    suspend fun search(keyword: String): List<MapSearchResult> = emptyList()
    /** 地图中心周边的可拍地点（风景名胜类 POI），按距离排序。 */
    suspend fun searchNearby(radiusMeters: Int = 3000): List<MapSearchResult> = emptyList()
    /** 坐标 → 可读地址；失败或无网络返回 null。 */
    suspend fun reverseGeocode(point: GeoPoint): String? = null

    fun setMyLocationEnabled(enabled: Boolean)

    fun setMarkers(markers: List<MapMarker>, onMarkerClick: (String) -> Unit)

    fun onMapClick(handler: (GeoPoint) -> Unit)

    fun onMapLongPress(handler: (GeoPoint) -> Unit)

    /** Optional live updates while the crosshair is visible. */
    fun onCenterMoving(handler: ((GeoPoint) -> Unit)?) = Unit

    fun onCenterChanged(handler: (GeoPoint, Float) -> Unit)

    fun center(): GeoPoint?

    /** 当前比例尺，供「回到我的位置」时沿用。 */
    fun zoom(): Float
}
