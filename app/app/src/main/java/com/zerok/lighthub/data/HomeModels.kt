package com.zerok.lighthub.data

import com.zerok.lighthub.core.model.EffectType
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Per-device settings used by scenes (captured) and shortcuts (edited). */
data class DeviceAction(
    val deviceId: String,
    val power: Boolean = true,
    /** 0..1000 */
    val brightness: Int? = null,
    val kelvin: Int? = null,
    val effect: EffectType? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("deviceId", deviceId)
        .put("power", power)
        .putOpt("brightness", brightness)
        .putOpt("kelvin", kelvin)
        .putOpt("effect", effect?.name)

    companion object {
        fun fromJson(o: JSONObject) = DeviceAction(
            deviceId = o.getString("deviceId"),
            power = o.optBoolean("power", true),
            brightness = if (o.has("brightness")) o.getInt("brightness") else null,
            kelvin = if (o.has("kelvin")) o.getInt("kelvin") else null,
            effect = if (o.has("effect")) EffectType.valueOf(o.getString("effect")) else null,
        )
    }
}

private fun JSONArray.putAll(actions: List<DeviceAction>): JSONArray {
    actions.forEach { put(it.toJson()) }
    return this
}

private fun JSONArray.toActions(): List<DeviceAction> =
    (0 until length()).map { DeviceAction.fromJson(getJSONObject(it)) }

data class DeviceGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val deviceIds: List<String>,
) {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("devices", JSONArray(deviceIds))

    companion object {
        fun fromJson(o: JSONObject) = DeviceGroup(
            id = o.getString("id"),
            name = o.getString("name"),
            deviceIds = o.getJSONArray("devices").let { a -> (0 until a.length()).map(a::getString) },
        )
    }
}

/** A named set of device actions: scenes and shortcuts. */
interface Plan {
    val id: String
    val name: String
    val actions: List<DeviceAction>
}

data class Scene(
    override val id: String = UUID.randomUUID().toString(),
    override val name: String,
    override val actions: List<DeviceAction>,
) : Plan {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("actions", JSONArray().putAll(actions))

    companion object {
        fun fromJson(o: JSONObject) = Scene(
            id = o.getString("id"),
            name = o.getString("name"),
            actions = o.getJSONArray("actions").toActions(),
        )
    }
}

data class Shortcut(
    override val id: String = UUID.randomUUID().toString(),
    override val name: String,
    override val actions: List<DeviceAction>,
    /** 所属场景；null = 首页「快捷操作」。 */
    val sceneId: String? = null,
) : Plan {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("actions", JSONArray().putAll(actions))
        .putOpt("sceneId", sceneId)

    companion object {
        fun fromJson(o: JSONObject) = Shortcut(
            id = o.getString("id"),
            name = o.getString("name"),
            actions = o.getJSONArray("actions").toActions(),
            sceneId = o.optString("sceneId").takeIf { it.isNotEmpty() },
        )
    }
}

/**
 * Puts the items whose key is in [keys] into that order, reusing the slots they already occupy;
 * items not listed keep their place. Lets a filtered view (e.g. one scene's shortcuts) be reordered.
 */
internal fun <T> List<T>.reorderedBy(keys: List<String>, key: (T) -> String): List<T> {
    val wanted = keys.toSet()
    val moving = keys.mapNotNull { k -> firstOrNull { key(it) == k } }.iterator()
    return map { if (key(it) in wanted && moving.hasNext()) moving.next() else it }
}
