package com.zerok.lighthub.map

import android.content.Context
import android.content.SharedPreferences

/** 视角和最近一次定位仅保存在本机，点位选中状态保留在进程内。 */
object PlaceMapSession {

    private var preferences: SharedPreferences? = null

    var camera: GeoPoint? = null
    var zoom: Float = DEFAULT_ZOOM
    var bearing: Float = 0f

    var fix: GeoPoint? = null
    var accuracyMeters: Float = 0f
    var address: String? = null
    var fixAt: Long = 0L

    /** 选中点位。表单保存后回填，避免回来时卡片丢了。 */
    var selectedId: String? = null

    const val DEFAULT_ZOOM = 16.5f

    fun restore(context: Context) {
        if (preferences != null) return
        val prefs = context.getSharedPreferences("place_map_session", Context.MODE_PRIVATE)
        camera = prefs.readPoint("camera")
        zoom = prefs.getFloat("zoom", DEFAULT_ZOOM)
        bearing = prefs.getFloat("bearing", 0f)
        fix = prefs.readPoint("fix")
        fixAt = prefs.getLong("fix_at", 0L)
        accuracyMeters = prefs.getFloat("accuracy", 0f)
        address = prefs.getString("address", null)
        preferences = prefs
    }

    fun saveCamera(point: GeoPoint, zoom: Float, bearing: Float) {
        if (camera == point && this.zoom == zoom && this.bearing == bearing) return
        camera = point
        this.zoom = zoom
        this.bearing = bearing
        preferences?.edit()?.putPoint("camera", point)
            ?.putFloat("zoom", zoom)?.putFloat("bearing", bearing)?.apply()
    }

    /** 标注机位只采用 60 秒内的定位，地图蓝点仍可显示上一次的位置。 */
    fun recentFix(now: Long = System.currentTimeMillis()): GeoPoint? =
        fix?.takeIf { now - fixAt in 0..60_000L }

    fun saveFix(point: GeoPoint, accuracy: Float, addr: String?) {
        fix = point
        accuracyMeters = accuracy
        address = addr
        fixAt = System.currentTimeMillis()
        preferences?.edit()?.putPoint("fix", point)
            ?.putLong("fix_at", fixAt)?.putFloat("accuracy", accuracy)?.putString("address", addr)?.apply()
    }

    private fun SharedPreferences.readPoint(key: String): GeoPoint? {
        val lat = getString("${key}_lat", null)?.toDoubleOrNull() ?: return null
        val lng = getString("${key}_lng", null)?.toDoubleOrNull() ?: return null
        return GeoPoint(lat, lng).takeIf { lat in -90.0..90.0 && lng in -180.0..180.0 }
    }

    private fun SharedPreferences.Editor.putPoint(key: String, point: GeoPoint): SharedPreferences.Editor =
        putString("${key}_lat", point.lat.toString()).putString("${key}_lng", point.lng.toString())
}
