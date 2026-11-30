package com.zerok.lighthub.data

import android.content.Context
import com.zerok.lighthub.core.driver.DriverFactory
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.LightDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** The user's fixtures. Fill `address` / `meshAddress` as they are discovered. */
object DeviceCatalog {
    val devices: List<LightDevice> = listOf(
        LightDevice(
            id = "gc150", name = "INKEE GC150", brand = Brand.GCSYNC, address = "",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
        ),
        LightDevice(
            id = "gc30", name = "INKEE GC30", brand = Brand.GCSYNC, address = "",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
        ),
        LightDevice(
            id = "gca30c", name = "INKEE GCA30C", brand = Brand.GCSYNC, address = "",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS),
        ),
        LightDevice(
            id = "ltf150w", name = "轻装时代 150W", brand = Brand.LTF, address = "",
            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS),
            minKelvin = 2700, maxKelvin = 6500,
        ),
        LightDevice(
            // wand 豌豆是全彩棒灯：RGBW + G/M，2700–7500K，支持 NANLINK 场景特效。
            id = "nanlink-pod", name = "南光 豌豆", brand = Brand.NANLINK, address = "",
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
        _drivers.value = buildDrivers()
    }

    fun removeDevice(id: String) {
        if (DeviceCatalog.devices.any { it.id == id }) {
            hiddenPresets.value = hiddenPresets.value + id
            persistHidden()
        }
        custom.value = custom.value.filterNot { it.id == id }
        persist()
        _drivers.value = buildDrivers()
    }

    fun driver(id: String): LightDriver? = drivers.value.firstOrNull { it.device.id == id }

    private fun buildDrivers(): List<LightDriver> {
        val hidden = hiddenPresets.value
        return (DeviceCatalog.devices.filterNot { it.id in hidden } + custom.value).map(factory::create)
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
                    .put("capabilities", JSONArray(d.capabilities.map { it.name })),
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

    private fun loadCustom(): List<LightDevice> = runCatching {
        val raw = prefs.getString("custom", null) ?: return emptyList()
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
            )
        }
    }.getOrDefault(emptyList())
}

internal fun nanlinkMeshAddress(stored: Int, deviceId: String): Int? =
    stored.takeIf { it in 1..0x7FFF }
        ?: deviceId.takeIf { it.startsWith("custom:nanlink:") }
            ?.substringAfterLast(':')?.toIntOrNull()?.takeIf { it in 1..0x7FFF }
