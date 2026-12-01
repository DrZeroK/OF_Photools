package com.zerok.lighthub.data

import android.content.Context
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.ConnectionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/** Groups, scenes and shortcuts, persisted in SharedPreferences. */
class HomeRepository(context: Context) {
    private val prefs = context.getSharedPreferences("lighthub_home", Context.MODE_PRIVATE)

    private val _groups = MutableStateFlow(loadGroups())
    private val _scenes = MutableStateFlow(loadScenes())
    private val _shortcuts = MutableStateFlow(loadShortcuts())

    val groups: StateFlow<List<DeviceGroup>> = _groups.asStateFlow()
    val scenes: StateFlow<List<Scene>> = _scenes.asStateFlow()
    val shortcuts: StateFlow<List<Shortcut>> = _shortcuts.asStateFlow()

    fun addGroup(group: DeviceGroup) = update(_groups, "groups") { it + group }
    fun removeGroup(id: String) = update(_groups, "groups") { list -> list.filterNot { it.id == id } }
    fun addScene(scene: Scene) = update(_scenes, "scenes") { it + scene }
    fun updateScene(scene: Scene) = update(_scenes, "scenes") { list -> list.map { if (it.id == scene.id) scene else it } }
    fun removeScene(id: String) {
        update(_scenes, "scenes") { list -> list.filterNot { it.id == id } }
        update(_shortcuts, "shortcuts") { list -> list.filterNot { it.sceneId == id } }
    }
    fun addShortcut(shortcut: Shortcut) = update(_shortcuts, "shortcuts") { it + shortcut }
    fun updateShortcut(shortcut: Shortcut) =
        update(_shortcuts, "shortcuts") { list -> list.map { if (it.id == shortcut.id) shortcut else it } }
    fun reorderGroups(ids: List<String>) = update(_groups, "groups") { list -> list.reorderedBy(ids) { it.id } }
    fun reorderScenes(ids: List<String>) = update(_scenes, "scenes") { list -> list.reorderedBy(ids) { it.id } }
    fun reorderShortcuts(ids: List<String>) = update(_shortcuts, "shortcuts") { list -> list.reorderedBy(ids) { it.id } }
    fun removeShortcut(id: String) = update(_shortcuts, "shortcuts") { list -> list.filterNot { it.id == id } }

    /** 删除设备时清掉群组/场景/快捷操作里对它的引用，避免留下指向已删除设备的幽灵项。 */
    fun purgeDevice(id: String) {
        update(_groups, "groups") { list ->
            list.map { group -> group.copy(deviceIds = group.deviceIds.filterNot { it == id }) }
        }
        update(_scenes, "scenes") { list ->
            list.map { scene -> scene.copy(actions = scene.actions.filterNot { it.deviceId == id }) }
        }
        update(_shortcuts, "shortcuts") { list ->
            list.map { shortcut -> shortcut.copy(actions = shortcut.actions.filterNot { it.deviceId == id }) }
        }
    }

    /** Applies [actions] to the matching drivers, connecting them first if needed. */
    suspend fun apply(actions: List<DeviceAction>, drivers: List<LightDriver>): Int {
        val byId = drivers.associateBy { it.device.id }
        var applied = 0
        for (action in actions) {
            val driver = byId[action.deviceId] ?: continue
            try {
                if (driver.connectionState.value !is ConnectionState.Connected) driver.connect()
                // 整个动作交给驱动一次下发：影器的亮度 / 色温必须并进同一帧，
                // 逐条 setXxx 会让前一帧被后一帧顶掉（见 GcsyncDriver.applySettings）。
                driver.applySettings(
                    power = action.power,
                    brightness = action.brightness,
                    kelvin = action.kelvin,
                    effect = action.effect,
                )
                applied++
            } catch (_: Exception) {
            }
        }
        return applied
    }

    private fun <T> update(flow: MutableStateFlow<List<T>>, key: String, transform: (List<T>) -> List<T>) {
        val next = transform(flow.value)
        flow.value = next
        prefs.edit().putString(key, toJson(next)).apply()
    }

    private fun toJson(list: List<*>): String {
        val array = JSONArray()
        list.forEach { item ->
            when (item) {
                is DeviceGroup -> array.put(item.toJson())
                is Scene -> array.put(item.toJson())
                is Shortcut -> array.put(item.toJson())
            }
        }
        return array.toString()
    }

    private fun loadGroups(): List<DeviceGroup> = runCatching {
        val raw = prefs.getString("groups", null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { DeviceGroup.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun loadScenes(): List<Scene> = runCatching {
        val raw = prefs.getString("scenes", null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { Scene.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun loadShortcuts(): List<Shortcut> = runCatching {
        val raw = prefs.getString("shortcuts", null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { Shortcut.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())
}
