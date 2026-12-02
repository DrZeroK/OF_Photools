package com.zerok.lighthub.map

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.PI

/**
 * 坐标与距离的纯函数集合。
 *
 * 相机的 EXIF 是 WGS-84，国内底图是 GCJ-02，两者相差 50–500 米，
 * 不转换会让导入的参考图落在隔壁街区。所以入库前一律过 [wgs84ToGcj02]。
 */
object GeoUtils {

    private const val A = 6378245.0                      // 克拉索夫斯基椭球长半轴
    private const val EE = 0.00669342162296594323        // 偏心率平方
    private const val EARTH_RADIUS_M = 6371008.8

    /** 粗略判断是否在国境外：境外不做偏移。 */
    fun outOfChina(lat: Double, lng: Double): Boolean =
        lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271

    fun wgs84ToGcj02(point: GeoPoint): GeoPoint {
        if (outOfChina(point.lat, point.lng)) return point
        var dLat = transformLat(point.lng - 105.0, point.lat - 35.0)
        var dLng = transformLng(point.lng - 105.0, point.lat - 35.0)
        val radLat = point.lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return GeoPoint(point.lat + dLat, point.lng + dLng)
    }

    /** 两点间球面距离（米）。 */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val h = sin(dLat / 2) * sin(dLat / 2) + sin(dLng / 2) * sin(dLng / 2) * cos(lat1) * cos(lat2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1 - h))
    }

    /** 从 a 看向 b 的方位角，0 = 正北，顺时针。 */
    fun bearingDegrees(from: GeoPoint, to: GeoPoint): Float {
        val lat1 = Math.toRadians(from.lat)
        val lat2 = Math.toRadians(to.lat)
        val dLng = Math.toRadians(to.lng - from.lng)
        val y = sin(dLng) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
        return (((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0)).toFloat()
    }

    /** 8 方位中文名，用于「机位朝西南」这种展示。 */
    fun compassLabel(degrees: Int?): String {
        if (degrees == null) return "未标注"
        val labels = listOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")
        val normalized = ((degrees % 360) + 360) % 360
        val index = ((normalized + 22) / 45) % 8
        return labels[index]
    }

    /**
     * 相机朝向与光线行进方向的夹角 → 顺光 / 侧光 / 逆光。
     * [lightAzimuth] 是光线射去的方向（太阳方位 + 180°），不是太阳本身的方位。
     */
    fun lightDirectionLabel(facing: Int?, lightAzimuth: Float?): String? {
        if (facing == null || lightAzimuth == null) return null
        var diff = abs(((facing - lightAzimuth) % 360 + 360) % 360)
        if (diff > 180) diff = 360 - diff
        return when {
            diff < 45 -> "顺光"
            diff < 135 -> "侧光"
            else -> "逆光"
        }
    }

    fun formatDistance(meters: Double): String = when {
        meters < 1000 -> "${meters.toInt()} m"
        meters < 10_000 -> String.format(java.util.Locale.US, "%.1f km", meters / 1000)
        else -> "${(meters / 1000).toInt()} km"
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
