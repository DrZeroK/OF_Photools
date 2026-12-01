package com.zerok.lighthub.map

import android.content.Context
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.zerok.lighthub.BuildConfig

/** 一次定位的结果。[point] 为空表示失败，原因在 [error]。 */
data class LocationFix(
    val point: GeoPoint?,
    val accuracyMeters: Float = 0f,
    val address: String? = null,
    val error: String? = null,
) {
    val ok: Boolean get() = point != null
}

interface LocationClient {
    fun requestOnce(onFix: (LocationFix) -> Unit)
    fun stop()
}

/**
 * 高德定位。室内 / 城市峡谷的 WiFi + 基站融合比纯 GPS 稳，
 * 逆地理编码能直接给出「XX 大厦」，影棚这种楼内目标很依赖这个。
 */
class AMapLocationProvider(private val context: Context) : LocationClient {

    private var client: AMapLocationClient? = null

    override fun requestOnce(onFix: (LocationFix) -> Unit) {
        stop()
        if (BuildConfig.AMAP_KEY.isBlank()) {
            onFix(LocationFix(point = null, error = "未配置地图 key"))
            return
        }
        try {
            AMapLocationClient.updatePrivacyShow(context, true, true)
            AMapLocationClient.updatePrivacyAgree(context, true)
            AMapLocationClient.setApiKey(BuildConfig.AMAP_KEY)

            val c = AMapLocationClient(context.applicationContext)
            val option = AMapLocationClientOption().apply {
                locationMode = AMapLocationClientOption.AMapLocationMode.Hight_Accuracy
                isOnceLocation = true
                isOnceLocationLatest = true
                isNeedAddress = true
                httpTimeOut = 10_000
            }
            c.setLocationOption(option)
            c.setLocationListener { location ->
                if (client !== c) return@setLocationListener
                if (location != null && location.errorCode == 0) {
                    onFix(
                        LocationFix(
                            point = GeoPoint(location.latitude, location.longitude),
                            accuracyMeters = location.accuracy,
                            address = location.address ?: location.poiName,
                        ),
                    )
                } else {
                    onFix(LocationFix(point = null, error = location?.errorInfo ?: "定位失败"))
                }
                stop()
            }
            client = c
            c.startLocation()
        } catch (t: Throwable) {
            onFix(LocationFix(point = null, error = t.message ?: "定位不可用"))
        }
    }

    override fun stop() {
        val c = client ?: return
        client = null
        runCatching { c.stopLocation() }
        runCatching { c.onDestroy() }
    }
}

object LocationClients {
    fun create(context: Context): LocationClient =
        if (BuildConfig.AMAP_KEY.isBlank()) NoLocationClient else AMapLocationProvider(context.applicationContext)
}

private object NoLocationClient : LocationClient {
    override fun requestOnce(onFix: (LocationFix) -> Unit) =
        onFix(LocationFix(point = null, error = "未配置地图 key"))

    override fun stop() = Unit
}
