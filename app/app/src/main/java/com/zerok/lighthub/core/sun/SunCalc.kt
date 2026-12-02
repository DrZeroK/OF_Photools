package com.zerok.lighthub.core.sun

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 本地计算日出日落与太阳方位（NOAA 太阳计算表的算法），不联网、不用第三方天文库。
 * 中低纬度误差约 ±1 分钟，足够回答「几点去、是不是逆光」。
 *
 * 方位角 0 = 正北，顺时针，与 [com.zerok.lighthub.map.GeoUtils.bearingDegrees] 同一口径。
 */
object SunCalc {

    /** 日出日落用的天顶角：90° + 大气折射 34′ + 太阳视半径 16′。 */
    private const val SUNRISE_ZENITH = 90.833

    data class SunPosition(
        /** 0 = 正北，顺时针 */
        val azimuth: Double,
        /** 地平线以上为正，未计大气折射 */
        val altitude: Double,
    )

    /**
     * [sunrise]/[sunset] 为 null 时看 [polarDay]：true = 极昼（整天不落），false = 极夜（整天不升）。
     */
    data class SunTimes(
        val sunrise: ZonedDateTime?,
        val sunset: ZonedDateTime?,
        val noon: ZonedDateTime,
        val polarDay: Boolean? = null,
    )

    fun position(lat: Double, lng: Double, at: Instant): SunPosition {
        val s = solar(at)
        val utcMinutes = (at.epochSecond.mod(86_400L)) / 60.0
        val hourAngle = rad(((utcMinutes + s.eqTimeMin + 4 * lng).mod(1440.0)) / 4 - 180)
        val phi = rad(lat)
        val zenith = acos((sin(phi) * sin(s.decl) + cos(phi) * cos(s.decl) * cos(hourAngle)).coerceIn(-1.0, 1.0))
        // Meeus：从正南起算的方位，+180 换成从正北起算
        val az = deg(atan2(sin(hourAngle), cos(hourAngle) * sin(phi) - tan(s.decl) * cos(phi))) + 180
        return SunPosition(azimuth = az.mod(360.0), altitude = 90 - deg(zenith))
    }

    /** [date] 是 [zone] 里的本地日期；返回值也落在该时区。 */
    fun times(lat: Double, lng: Double, date: LocalDate, zone: ZoneId): SunTimes {
        // 以 UTC 当天 0 点为基准，正午 ≈ 720 − 4·经度 分钟；时区与经度错位（如基里巴斯 UTC+14
        // 在西经）时正午会落到本地前后一天，按本地日期差把基准挪回来。
        val utcDay = date.atStartOfDay(ZoneOffset.UTC).toInstant()
        val rough = utcDay.plusSeconds(((720 - 4 * lng) * 60).toLong()).atZone(zone).toLocalDate()
        val base = utcDay.plusSeconds(86_400L * (date.toEpochDay() - rough.toEpochDay()))
        fun at(minutes: Double): Instant = base.plusMillis((minutes * 60_000).toLong())

        var noonMin = 720 - 4 * lng - solar(at(720 - 4 * lng)).eqTimeMin
        noonMin = 720 - 4 * lng - solar(at(noonMin)).eqTimeMin
        val noon = at(noonMin).atZone(zone)

        // 先用正午的赤纬估一次，再用估出的时刻重算一次（赤纬一天内会变）
        fun event(sign: Int): Pair<Instant?, Boolean?> {
            var t = noonMin
            repeat(2) {
                val s = solar(at(t))
                val cosH = cos(rad(SUNRISE_ZENITH)) / (cos(rad(lat)) * cos(s.decl)) - tan(rad(lat)) * tan(s.decl)
                if (cosH > 1) return null to false
                if (cosH < -1) return null to true
                t = 720 - 4 * lng - s.eqTimeMin + sign * 4 * deg(acos(cosH))
            }
            return at(t) to null
        }
        val (rise, risePolar) = event(-1)
        val (set, setPolar) = event(+1)
        return SunTimes(
            sunrise = rise?.atZone(zone),
            sunset = set?.atZone(zone),
            noon = noon,
            polarDay = risePolar ?: setPolar,
        )
    }

    /**
     * 底部卡的一行：「日出 05:41 · 日落 19:15 · 现在逆光」。
     * 太阳在地平线上时按此刻判断光向，否则按今天日落那一刻；没标朝向就不判断。
     */
    fun brief(lat: Double, lng: Double, facing: Int?, now: ZonedDateTime): String {
        val t = times(lat, lng, now.toLocalDate(), now.zone)
        val hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        val head = when (t.polarDay) {
            true -> "今日极昼"
            false -> "今日极夜"
            // 四舍五入到分钟，与公开日出日落表一致
            null -> "日出 ${t.sunrise!!.plusSeconds(30).format(hm)} · 日落 ${t.sunset!!.plusSeconds(30).format(hm)}"
        }
        val current = position(lat, lng, now.toInstant())
        val (whenLabel, sunAz) = when {
            current.altitude > 0 -> "现在" to current.azimuth
            t.sunset != null -> "日落时" to position(lat, lng, t.sunset.toInstant()).azimuth
            else -> return head
        }
        // lightDirectionLabel 要的是光线行进方向，即太阳方位的反方向
        val light = com.zerok.lighthub.map.GeoUtils.lightDirectionLabel(facing, ((sunAz + 180) % 360).toFloat())
            ?: return head
        return "$head · $whenLabel$light"
    }

    private class Solar(val decl: Double, val eqTimeMin: Double)

    private fun solar(at: Instant): Solar {
        val jd = at.toEpochMilli() / 86_400_000.0 + 2_440_587.5
        val t = (jd - 2_451_545.0) / 36_525.0
        val l0 = (280.46646 + t * (36_000.76983 + t * 0.0003032)).mod(360.0)
        val m = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val c = sin(rad(m)) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(rad(2 * m)) * (0.019993 - 0.000101 * t) +
            sin(rad(3 * m)) * 0.000289
        val omega = 125.04 - 1934.136 * t
        val lambda = l0 + c - 0.00569 - 0.00478 * sin(rad(omega))
        val eps0 = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60
        val eps = rad(eps0 + 0.00256 * cos(rad(omega)))
        val decl = asin(sin(eps) * sin(rad(lambda)))
        val y = tan(eps / 2).let { it * it }
        val l0r = rad(l0)
        val mr = rad(m)
        val eq = y * sin(2 * l0r) - 2 * e * sin(mr) + 4 * e * y * sin(mr) * cos(2 * l0r) -
            0.5 * y * y * sin(4 * l0r) - 1.25 * e * e * sin(2 * mr)
        return Solar(decl, 4 * deg(eq))
    }

    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI
}
