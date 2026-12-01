package com.zerok.lighthub.core.sun

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SunCalcTest {

    private val cst = ZoneId.of("Asia/Shanghai")

    private class City(val name: String, val lat: Double, val lng: Double)

    private val beijing = City("北京", 39.9042, 116.4074)
    private val shanghai = City("上海", 31.2304, 121.4737)
    private val guangzhou = City("广州", 23.1291, 113.2644)

    /** 黄金值：timeanddate.com 2026 年对应日期的日出 / 日落（北京时间，分钟级）；广州与北京冬至日落已逐条核对。 */
    private val golden = listOf(
        Triple(beijing, "2026-03-20", "06:17" to "18:24"),
        Triple(beijing, "2026-06-21", "04:46" to "19:46"),
        Triple(beijing, "2026-12-21", "07:33" to "16:52"),
        Triple(shanghai, "2026-03-20", "05:59" to "18:07"),
        Triple(shanghai, "2026-06-21", "04:50" to "19:01"),
        Triple(shanghai, "2026-12-21", "06:51" to "16:53"),
        Triple(guangzhou, "2026-03-20", "06:31" to "18:37"),
        Triple(guangzhou, "2026-06-21", "05:41" to "19:15"),
        Triple(guangzhou, "2026-12-21", "07:03" to "17:46"),
    )

    private fun assertNear(label: String, expected: String, actual: ZonedDateTime?, toleranceMin: Long = 2) {
        requireNotNull(actual) { "$label 为 null" }
        val diff = Duration.between(actual.toLocalTime(), LocalTime.parse(expected)).abs().toMinutes()
        assertTrue("$label 期望 $expected 实际 ${actual.toLocalTime()}", diff <= toleranceMin)
    }

    @Test
    fun sunriseSunset_matchGoldenValuesForThreeCities() {
        golden.forEach { (city, date, expected) ->
            val t = SunCalc.times(city.lat, city.lng, LocalDate.parse(date), cst)
            assertNear("${city.name} $date 日出", expected.first, t.sunrise)
            assertNear("${city.name} $date 日落", expected.second, t.sunset)
            assertNull(t.polarDay)
        }
    }

    @Test
    fun noon_sunIsDueSouthAtExpectedAltitude() {
        // 夏至北京正午：太阳正南，高度 ≈ 90 − 39.9 + 23.44 = 73.5°
        val t = SunCalc.times(beijing.lat, beijing.lng, LocalDate.parse("2026-06-21"), cst)
        val p = SunCalc.position(beijing.lat, beijing.lng, t.noon.toInstant())
        assertEquals(180.0, p.azimuth, 0.5)
        assertEquals(73.5, p.altitude, 0.3)
    }

    @Test
    fun sunsetAzimuth_northwestInSummerSouthwestInWinter() {
        val summer = SunCalc.times(beijing.lat, beijing.lng, LocalDate.parse("2026-06-21"), cst)
        val winter = SunCalc.times(beijing.lat, beijing.lng, LocalDate.parse("2026-12-21"), cst)
        val summerAz = SunCalc.position(beijing.lat, beijing.lng, summer.sunset!!.toInstant()).azimuth
        val winterAz = SunCalc.position(beijing.lat, beijing.lng, winter.sunset!!.toInstant()).azimuth
        // 北京夏至日落约 302°，冬至约 240°（timeanddate）
        assertEquals(302.0, summerAz, 1.5)
        assertEquals(240.0, winterAz, 1.5)
        val atSunset = SunCalc.position(beijing.lat, beijing.lng, summer.sunset.toInstant()).altitude
        assertEquals(-0.83, atSunset, 0.2)
    }

    @Test
    fun farLongitudes_eventsStayOnRequestedLocalDate() {
        listOf(
            Triple(-36.85, 174.76, "Pacific/Auckland"),
            Triple(21.31, -157.86, "Pacific/Honolulu"),
            Triple(34.05, -118.24, "America/Los_Angeles"),
            Triple(1.87, -157.4, "Pacific/Kiritimati"), // UTC+14，经度却在西经
        ).forEach { (lat, lng, zoneId) ->
            val date = LocalDate.parse("2026-12-01")
            val t = SunCalc.times(lat, lng, date, ZoneId.of(zoneId))
            assertEquals("$zoneId 日出日期", date, t.sunrise!!.toLocalDate())
            assertEquals("$zoneId 日落日期", date, t.sunset!!.toLocalDate())
            assertTrue(t.sunrise.isBefore(t.noon) && t.noon.isBefore(t.sunset))
        }
    }

    @Test
    fun highLatitude_reportsPolarDayAndNight() {
        val tromso = ZoneId.of("Europe/Oslo")
        val summer = SunCalc.times(69.65, 18.96, LocalDate.parse("2026-06-21"), tromso)
        assertNull(summer.sunrise)
        assertNull(summer.sunset)
        assertEquals(true, summer.polarDay)
        val winter = SunCalc.times(69.65, 18.96, LocalDate.parse("2026-12-21"), tromso)
        assertNull(winter.sunrise)
        assertEquals(false, winter.polarDay)
    }

    @Test
    fun brief_judgesLightFromCurrentSunOrSunset() {
        val d = LocalDate.parse("2026-06-21")
        // 傍晚 18:30 太阳在西北偏西：朝西北拍是逆光，朝东南拍是顺光
        val evening = ZonedDateTime.of(d, LocalTime.of(18, 30), cst)
        assertEquals("日出 04:46 · 日落 19:46 · 现在逆光", SunCalc.brief(beijing.lat, beijing.lng, 300, evening))
        assertEquals("日出 04:46 · 日落 19:46 · 现在顺光", SunCalc.brief(beijing.lat, beijing.lng, 120, evening))
        // 夜里改按日落那一刻判断；没标朝向只给时间
        val night = ZonedDateTime.of(d, LocalTime.of(22, 0), cst)
        assertEquals("日出 04:46 · 日落 19:46 · 日落时逆光", SunCalc.brief(beijing.lat, beijing.lng, 300, night))
        assertEquals("日出 04:46 · 日落 19:46", SunCalc.brief(beijing.lat, beijing.lng, null, night))
        val tromsoNight = ZonedDateTime.of(LocalDate.parse("2026-12-21"), LocalTime.NOON, ZoneId.of("Europe/Oslo"))
        assertEquals("今日极夜", SunCalc.brief(69.65, 18.96, 180, tromsoNight))
    }
}
