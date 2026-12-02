package com.zerok.lighthub.core.model

import com.zerok.lighthub.map.GeoUtils
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** 白棚 / 置景棚：按可拍内容分，不按装修分（design §6.1）。 */
enum class StudioKind(val label: String) { WHITE("白棚"), SET("置景棚") }

/**
 * 公开目录里的信息从哪来。没有来源的条目一律不展示（design §6.4 / §4.21）：
 * - [AUTHORIZED]：商家书面授权，必须带授权日期；
 * - [PUBLIC]：商家自己公开的信息，必须带可核对的链接。
 */
enum class StudioSourceType(val label: String) { AUTHORIZED("商家授权"), PUBLIC("公开信息") }

data class StudioSource(
    val type: StudioSourceType,
    /** 署名，例如商家名或公开页面标题 */
    val name: String,
    val url: String = "",
    val authorizedAt: LocalDate? = null,
)

/**
 * 公开目录里的一个影棚。随 App 打包（`assets/places/studios.json`），只读；
 * 收藏等私有状态另存在本机，不写回这里。坐标 GCJ-02、楼栋级精度。
 */
data class Studio(
    val id: String,
    val name: String,
    val kind: StudioKind,
    val lat: Double,
    val lng: Double,
    val address: String,
    val floor: String = "",
    /** 「货梯上 3 楼，蓝色卷帘门」——找棚真正卡住的地方 */
    val entrance: String = "",
    val areaSqm: Int? = null,
    val ceilingM: Double? = null,
    val cycWall: String = "",
    val power: String = "",
    val naturalLight: Boolean = false,
    val priceNote: String = "",
    val phone: String = "",
    val bookingUrl: String = "",
    val parking: String = "",
    val gearRental: Boolean = false,
    /** 信息最后核对日期，必须展示 */
    val updatedAt: LocalDate,
    val source: StudioSource,
    /** 虚构的示例条目（只在 debug 包里），界面必须标出 */
    val sample: Boolean = false,
)

object StudioDirectory {

    /** 超过这么久没核对，卡片标灰并提示可能已过期。 */
    const val STALE_DAYS = 183L

    data class Parsed(val studios: List<Studio>, val rejected: List<String>)

    fun isStale(studio: Studio, today: LocalDate): Boolean = studio.updatedAt.plusDays(STALE_DAYS).isBefore(today)

    /** 楼栋级精度，不给「1.23 km」这种伪精确距离。 */
    fun approxDistance(meters: Double): String = when {
        meters < 1000 -> "约 ${((meters / 100).toInt().coerceAtLeast(1)) * 100} m"
        meters < 10_000 -> String.format(java.util.Locale.US, "约 %.1f km", meters / 1000)
        else -> "约 ${(meters / 1000).toInt()} km"
    }

    /**
     * 解析并校验整份目录。坏条目跳过并记下原因，不影响其它条目；整份 JSON 坏了返回空目录。
     */
    fun parse(json: String): Parsed {
        val array = runCatching { JSONArray(json) }.getOrElse { return Parsed(emptyList(), listOf("目录不是 JSON 数组")) }
        val studios = mutableListOf<Studio>()
        val rejected = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            val result = obj?.let(::parseOne) ?: Result.failure(IllegalArgumentException("不是对象"))
            result.fold(
                onSuccess = { studio ->
                    if (studios.any { it.id == studio.id }) rejected += "#$i ${studio.id}: id 重复"
                    else studios += studio
                },
                onFailure = { rejected += "#$i ${obj?.optString("id").orEmpty()}: ${it.message}" },
            )
        }
        return Parsed(studios, rejected)
    }

    private fun parseOne(o: JSONObject): Result<Studio> = runCatching {
        fun text(key: String) = o.optString(key, "").trim()
        fun required(key: String) = text(key).ifEmpty { throw IllegalArgumentException("缺少 $key") }
        fun date(raw: String, key: String): LocalDate =
            try { LocalDate.parse(raw) } catch (_: DateTimeParseException) { throw IllegalArgumentException("$key 不是 yyyy-MM-dd") }

        val kind = StudioKind.entries.firstOrNull { it.name == text("kind") }
            ?: throw IllegalArgumentException("kind 只能是 WHITE / SET")
        val lat = o.optDouble("lat", Double.NaN)
        val lng = o.optDouble("lng", Double.NaN)
        require(!lat.isNaN() && !lng.isNaN() && !GeoUtils.outOfChina(lat, lng)) { "坐标缺失或不在国内（需 GCJ-02）" }

        val src = o.optJSONObject("source") ?: throw IllegalArgumentException("缺少 source")
        val type = StudioSourceType.entries.firstOrNull { it.name == src.optString("type") }
            ?: throw IllegalArgumentException("source.type 只能是 AUTHORIZED / PUBLIC")
        val sourceName = src.optString("name").trim().ifEmpty { throw IllegalArgumentException("缺少 source.name") }
        val url = src.optString("url").trim()
        val authorizedAt = src.optString("authorizedAt").trim().takeIf { it.isNotEmpty() }?.let { date(it, "source.authorizedAt") }
        when (type) {
            StudioSourceType.AUTHORIZED -> requireNotNull(authorizedAt) { "商家授权条目缺少 source.authorizedAt" }
            StudioSourceType.PUBLIC -> require(url.startsWith("https://") || url.startsWith("http://")) { "公开信息条目缺少可核对的 source.url" }
        }

        Studio(
            id = required("id"),
            name = required("name"),
            kind = kind,
            lat = lat,
            lng = lng,
            address = required("address"),
            floor = text("floor"),
            entrance = text("entrance"),
            areaSqm = o.optInt("areaSqm", 0).takeIf { it > 0 },
            ceilingM = o.optDouble("ceilingM", 0.0).takeIf { it > 0 },
            cycWall = text("cycWall"),
            power = text("power"),
            naturalLight = o.optBoolean("naturalLight", false),
            priceNote = text("priceNote"),
            phone = text("phone"),
            bookingUrl = text("bookingUrl").takeIf { it.startsWith("https://") }.orEmpty(),
            parking = text("parking"),
            gearRental = o.optBoolean("gearRental", false),
            updatedAt = date(required("updatedAt"), "updatedAt"),
            source = StudioSource(type, sourceName, url, authorizedAt),
            sample = o.optBoolean("sample", false),
        )
    }

    /** 「信息有误 / 申请下架」的纠错文本，由用户主动通过分享发出；不含任何本机私有数据。 */
    fun correctionText(studio: Studio, takedown: Boolean): String = buildString {
        appendLine(if (takedown) "【影棚目录 · 申请下架】" else "【影棚目录 · 信息有误】")
        appendLine("条目：${studio.name}（id: ${studio.id}）")
        appendLine("当前信息核对于：${studio.updatedAt}")
        appendLine(if (takedown) "下架原因（商家本人请注明身份）：" else "哪里不对、正确的是：")
    }
}
