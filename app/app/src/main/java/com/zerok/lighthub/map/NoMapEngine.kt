package com.zerok.lighthub.map

import android.view.ViewGroup

/**
 * 没有地图 key 时的占位实现：不创建任何地图 View，界面改画一张说明卡。
 * 这样 CI、没配 key 的贡献者、以及降级场景都不会看到黑屏或崩溃。
 */
class NoMapEngine : MapEngine {

    override val available: Boolean = false

    override fun attach(container: ViewGroup, prewarm: Boolean) = Unit
    override fun resume() = Unit
    override fun pause() = Unit
    override fun destroy() = Unit
    override fun moveCamera(target: GeoPoint, zoom: Float, animate: Boolean, northUp: Boolean) = Unit
    override fun setMyLocationEnabled(enabled: Boolean) = Unit
    override fun setMarkers(markers: List<MapMarker>, onMarkerClick: (String) -> Unit) = Unit
    override fun onMapClick(handler: (GeoPoint) -> Unit) = Unit
    override fun onMapLongPress(handler: (GeoPoint) -> Unit) = Unit
    override fun onCenterChanged(handler: (GeoPoint, Float) -> Unit) = Unit
    override fun center(): GeoPoint? = null
    override fun zoom(): Float = AMapEngine.DEFAULT_ZOOM
}
