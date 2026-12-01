package com.zerok.lighthub.data

import android.content.Context
import com.zerok.lighthub.core.driver.DriverFactory
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LydAddress
import com.zerok.lighthub.core.model.currentLydModel
import com.zerok.lighthub.core.model.withLydModel
import com.zerok.lighthub.driver.ltf.LydBroadcastDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** The user's fixtures. Fill `address` / `meshAddress` as they are discovered. */
object DeviceCatalog {
    val devices: List<LightDevice> = listOf(
        LightDevice(
            id = "gc150", name = "INKEE GC150", brand = Brand.GCSYNC, address = "", model = "GC150",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
        ),
        LightDevice(
            id = "gc30", name = "INKEE GC30", brand = Brand.GCSYNC, address = "", model = "GC30",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
        ),
        LightDevice(
            id = "gca30c", name = "INKEE GCA30C", brand = Brand.GCSYNC, address = "", model = "GCA30C",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
        ),
        LightDevice(
            id = "ltf150w", name = "轻装时代 150W", brand = Brand.LTF, address = "", model = "Mi150（双色温）",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS),
            minKelvin = 2700, maxKelvin = 6500,
        ),
        LightDevice(
            // wand 豌豆是全彩棒灯：RGBW + G/M，2700–7500K，支持 NANLINK 场景特效。
            id = "nanlink-pod", name = "南光 豌豆", brand = Brand.NANLINK, address = "", model = "wand 豌豆",
            capabilities = setOf(
                Capability.BRIGHTNESS, Capability.CCT, Capability.GM,
                Capability.HSI, Capability.EFFECTS,
            ),
            minKelvin = 2700, maxKelvin = 7500,
        ),
    )
}

class DeviceRepository(context: Context) {
    private val appContext = context.applicationContext
    private val factory = DriverFactory(appContext)
    private val prefs = appContext.getSharedPreferences("lighthub_devices", Context.MODE_PRIVATE)
    /** Disconnects drivers dropped from the list; lives as long as the app. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val custom = MutableStateFlow(loadCustom())
    /** 被用户删掉的内置预设（GC150/GC30 等），持久化后不再出现在列表里。 */
    private val hiddenPresets = MutableStateFlow(loadHidden())

    private val _drivers = MutableStateFlow(buildDrivers())
    val drivers: StateFlow<List<LightDriver>> = _drivers.asStateFlow()

    fun addDevice(device: LightDevice) {
        val devices = custom.value
        if (hiddenPresets.value.contains(device.id)) {
            hiddenPresets.value = hiddenPresets.value - device.id
            persistHidden()
        }
        val existing = devices.firstOrNull { it.id == device.id }
            ?: devices.firstOrNull {
                device.brand == Brand.NANLINK && it.brand == device.brand &&
                    it.address.equals(device.address, ignoreCase = true)
            }
        if (existing != null) {
            if (device.brand != Brand.NANLINK) return
            custom.value = devices.map {
                if (it.id == existing.id) device.copy(id = existing.id, name = existing.name) else it
            }
        } else {
            custom.value = devices + device
        }
        persist()
        setDrivers(buildDrivers(_drivers.value))
    }

    fun removeDevice(id: String) {
        if (DeviceCatalog.devices.any { it.id == id }) {
            hiddenPresets.value = hiddenPresets.value + id
            persistHidden()
        }
        custom.value = custom.value.filterNot { it.id == id }
        persist()
        setDrivers(buildDrivers(_drivers.value))
    }

    /**
     * 更新一台自定义设备（目前用于 MODE2 详情页切换灯型）。
     *
     * 只替换这一台对应的 driver：换型号不该让首页其它正在连接的灯掉线。
     * 旧的 MODE2 驱动可能仍在 1.6s 广播窗口内，先同步停掉再换，避免残留广播。
     */
    fun updateDevice(id: String, transform: (LightDevice) -> LightDevice) {
        val current = custom.value.firstOrNull { it.id == id } ?: return
        val updated = transform(current)
        custom.value = custom.value.map { if (it.id == id) updated else it }
        persist()
        setDrivers(_drivers.value.map { if (it.device.id == id) factory.create(updated) else it })
    }

    /** Renames a device. A built-in preset is copied into the user's list (same id) so the name persists. */
    fun renameDevice(id: String, name: String) {
        if (custom.value.any { it.id == id }) return updateDevice(id) { it.copy(name = name) }
        val preset = DeviceCatalog.devices.firstOrNull { it.id == id } ?: return
        val renamed = preset.copy(name = name)
        hiddenPresets.value = hiddenPresets.value + id
        persistHidden()
        custom.value = custom.value + renamed
        persist()
        // Rebuild only this light's driver so other lights stay connected.
        setDrivers(_drivers.value.map { if (it.device.id == id) factory.create(renamed) else it })
    }

    fun driver(id: String): LightDriver? = drivers.value.firstOrNull { it.device.id == id }

    /** User order from the home list's long-press drag; keeps the existing drivers so nothing reconnects. */
    fun reorderDevices(ids: List<String>) {
        _drivers.value = _drivers.value.reorderedBy(ids) { it.device.id }
        prefs.edit().putString("order", _drivers.value.joinToString(",") { it.device.id }).apply()
    }

    /** Reuses [current] drivers whose device is unchanged, so adding or removing one light keeps the others connected. */
    private fun buildDrivers(current: List<LightDriver> = emptyList()): List<LightDriver> {
        val hidden = hiddenPresets.value
        val order = prefs.getString("order", null)?.split(',').orEmpty()
        val existing = current.associateBy { it.device.id }
        // Devices missing from the saved order (newly added) go last; sortedBy is stable.
        val devices = (DeviceCatalog.devices.filterNot { it.id in hidden } + custom.value)
            .sortedBy { order.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        return reuseDrivers(current, devices, factory::create)
    }

    /** Publishes [next] and retires every old driver it no longer holds, so no GATT link, broadcast or scope is orphaned. */
    private fun setDrivers(next: List<LightDriver>) {
        val dropped = droppedDrivers(_drivers.value, next)
        _drivers.value = next
        dropped.forEach { old ->
            // A MODE2 broadcast may still be inside its 1.6s window; stop it before the replacement advertises.
            (old as? LydBroadcastDriver)?.shutdown()
            scope.launch {
                runCatching { old.disconnect() }
                old.close()
            }
        }
    }

    private fun persist() {
        val array = JSONArray()
        custom.value.forEach { d ->
            array.put(
                JSONObject()
                    .put("id", d.id)
                    .put("name", d.name)
                    .put("brand", d.brand.name)
                    .put("address", d.address)
                    .put("meshAddress", d.meshAddress)
                    .put("minKelvin", d.minKelvin)
                    .put("maxKelvin", d.maxKelvin)
                    .put("capabilities", JSONArray(d.capabilities.map { it.name }))
                    .put("lydChannel", d.lydAddress?.channel ?: 0)
                    .put("lydGroup", d.lydAddress?.group?.toString() ?: "")
                    .put("model", d.model ?: ""),
            )
        }
        prefs.edit().putString("custom", array.toString()).apply()
    }

    private fun persistHidden() {
        prefs.edit().putString("hidden_presets", hiddenPresets.value.joinToString(",")).apply()
    }

    private fun loadHidden(): Set<String> =
        prefs.getString("hidden_presets", null)
            ?.split(',')
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()

    private fun loadCustom(): List<LightDevice> = prefs.readOrBackup("custom", emptyList()) { raw ->
        val array = JSONArray(raw)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val caps = o.getJSONArray("capabilities")
            val id = o.getString("id")
            val brand = Brand.valueOf(o.getString("brand"))
            LightDevice(
                id = id,
                name = o.getString("name"),
                brand = brand,
                address = o.getString("address"),
                meshAddress = if (brand == Brand.NANLINK) {
                    nanlinkMeshAddress(o.optInt("meshAddress"), id)
                } else {
                    o.optInt("meshAddress").takeIf { it in 1..0x7FFF }
                },
                // 老版本保存的影器设备没有 EFFECTS，升级后自动补齐；
                // 是否彩色（HSI）仍按用户添加时选的灯型保留，决定特效上限是 M12 还是全部 16 个。
                capabilities = (0 until caps.length())
                    .map { Capability.valueOf(caps.getString(it)) }
                    .toSet()
                    .let { if (brand == Brand.GCSYNC) it + Capability.EFFECTS else it },
                minKelvin = o.getInt("minKelvin"),
                maxKelvin = o.getInt("maxKelvin"),
                // 老版本没有这两个键 → null，走 MODE1 蓝牙直连，天然兼容。
                lydAddress = runCatching {
                    val ch = o.optInt("lydChannel")
                    val gr = o.optString("lydGroup").firstOrNull()
                    if (ch in 1..100 && gr != null && gr in 'A'..'F') LydAddress(ch, gr) else null
                }.getOrNull(),
                // 老版本没有 model 键 → null，由 currentLydModel() 回落为通用全功能型号。
                model = o.optString("model").takeIf { it.isNotBlank() },
            ).let { d ->
                // MODE2 capabilities follow the model table, so catalog changes (e.g. Mi150 gaining effects) reach saved lights.
                if (d.lydAddress != null && d.model != null) d.withLydModel(d.currentLydModel()) else d
            }
        }
    }
}

/** One driver per device, in [devices] order; a device equal to its current driver's keeps that driver (and its connection). */
internal fun reuseDrivers(
    current: List<LightDriver>,
    devices: List<LightDevice>,
    create: (LightDevice) -> LightDriver,
): List<LightDriver> {
    val existing = current.associateBy { it.device.id }
    return devices.map { d -> existing[d.id]?.takeIf { it.device == d } ?: create(d) }
}

/** Drivers in [old] that [next] no longer holds (by identity): they must be disconnected and closed. */
internal fun droppedDrivers(old: List<LightDriver>, next: List<LightDriver>): List<LightDriver> {
    val kept = next.toSet()
    return old.filterNot { it in kept }
}

internal fun nanlinkMeshAddress(stored: Int, deviceId: String): Int? =
    stored.takeIf { it in 1..0x7FFF }
        ?: deviceId.takeIf { it.startsWith("custom:nanlink:") }
            ?.substringAfterLast(':')?.toIntOrNull()?.takeIf { it in 1..0x7FFF }
