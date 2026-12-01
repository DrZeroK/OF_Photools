package com.zerok.lighthub.core.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 外景点位的类型。用于地图标记样式与筛选。 */
enum class SpotKind(val label: String) {
    SEASCAPE("海景"),
    MOUNTAIN("山野"),
    CITY("城市"),
    RUIN("废墟"),
    PARK("公园"),
    NIGHT("夜景"),
    OTHER("其他");

    companion object {
        fun fromName(name: String?): SpotKind = entries.firstOrNull { it.name == name } ?: OTHER
    }
}

/** 点位的来源：自己标的，还是内置精选包里带的。 */
enum class SpotSource { MINE, CURATED }

/**
 * 一个摄影点位。坐标之外还带「怎么拍」的档案，
 * 目的是第二次去同一个地方时能直接翻出上次的朝向与布光。
 *
 * 坐标一律 GCJ-02，由调用方保证（相机 EXIF 的 WGS-84 需先过 GeoUtils）。
 */
data class Spot(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: SpotKind = SpotKind.OTHER,
    val lat: Double,
    val lng: Double,
    /** 标注时的 GPS 精度（米），0 表示没有记录 */
    val accuracyMeters: Float = 0f,
    val address: String = "",
    val source: SpotSource = SpotSource.MINE,
    val tags: List<String> = emptyList(),
    /** 最佳拍摄时段，例如「日落前 30 分钟」 */
    val bestTime: String = "",
    /** 相机朝向，0..359，0 = 正北 */
    val facing: Int? = null,
    val note: String = "",
    /** 参考图文件名，相对 filesDir/places/{id}/ */
    val photos: List<String> = emptyList(),
    /** 关联的灯光场景 id，到场可一键布光 */
    val sceneId: String? = null,
    val star: Boolean = false,
    val visitedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {

    fun matchesSearch(keyword: String): Boolean =
        name.contains(keyword, ignoreCase = true) || address.contains(keyword, ignoreCase = true) ||
            tags.any { it.contains(keyword, ignoreCase = true) }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("kind", kind.name)
        .put("lat", lat)
        .put("lng", lng)
        .put("accuracy", accuracyMeters.toDouble())
        .put("address", address)
        .put("source", source.name)
        .put("tags", JSONArray(tags))
        .put("bestTime", bestTime)
        .putOpt("facing", facing)
        .put("note", note)
        .put("photos", JSONArray(photos))
        .putOpt("sceneId", sceneId)
        .put("star", star)
        .putOpt("visitedAt", visitedAt)
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(o: JSONObject): Spot = Spot(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = o.optString("name"),
            kind = SpotKind.fromName(o.optString("kind")),
            lat = o.optDouble("lat", 0.0),
            lng = o.optDouble("lng", 0.0),
            accuracyMeters = o.optDouble("accuracy", 0.0).toFloat(),
            address = o.optString("address"),
            source = runCatching { SpotSource.valueOf(o.optString("source")) }.getOrDefault(SpotSource.MINE),
            tags = o.optJSONArray("tags")?.toStringList().orEmpty(),
            bestTime = o.optString("bestTime"),
            facing = if (o.has("facing") && !o.isNull("facing")) o.optInt("facing") else null,
            note = o.optString("note"),
            photos = o.optJSONArray("photos")?.toStringList().orEmpty(),
            // optString 会把 JSON null 变成字面量 "null"，必须先判 isNull。
            sceneId = if (o.has("sceneId") && !o.isNull("sceneId")) {
                o.optString("sceneId").takeIf { it.isNotBlank() }
            } else {
                null
            },
            star = o.optBoolean("star", false),
            visitedAt = if (o.has("visitedAt") && !o.isNull("visitedAt")) o.optLong("visitedAt") else null,
            updatedAt = o.optLong("updatedAt", 0L),
        )

        /** 把「海景 礁石、逆光」这类手输文本拆成标签。逗号、顿号、空格都算分隔符。 */
        fun parseTags(raw: String): List<String> = raw
            .split(' ', ',', '，', '、', '/', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
    }
}

/** 用于「最佳时段」的快捷选项，避免每次都手打。 */
val SPOT_TIME_PRESETS = listOf("日出前", "上午", "正午", "日落前", "蓝调", "夜间")

private fun JSONArray.toStringList(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
