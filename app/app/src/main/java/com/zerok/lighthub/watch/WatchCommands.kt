package com.zerok.lighthub.watch

import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.data.Plan
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal suspend fun watchReply(
    request: JSONObject,
    drivers: List<LightDriver>,
    plans: List<Plan>,
    applyPlan: suspend (Plan) -> Int,
): JSONObject {
    val result = JSONObject()
    try {
        val op = request.getString("op")
        when (op) {
            "list" -> Unit
            "plan" -> {
                val plan = plans.firstOrNull { it.id == request.getString("id") } ?: error("预设已移除")
                val count = applyPlan(plan)
                result.put("message", "已下发 $count/${plan.actions.size} 项")
            }
            "power", "brightness", "kelvin" -> {
                val driver = drivers.firstOrNull { it.device.id == request.getString("id") } ?: error("灯具已移除")
                val device = driver.device
                val value = request.get("value") as? Int ?: error("参数必须是整数")
                val range = when (op) {
                    "power" -> 0..1
                    "brightness" -> 0..1000
                    else -> device.minKelvin..device.maxKelvin
                }
                require(value in range) { "超出灯具范围" }
                val capability = if (op == "kelvin") Capability.CCT else Capability.BRIGHTNESS
                require(device.supports(capability)) { "灯具不支持此操作" }
                if (driver.connectionState.value !is ConnectionState.Connected) driver.connect()
                check(driver.connectionState.value is ConnectionState.Connected) { "灯具连接失败" }
                when (op) {
                    "power" -> driver.setPower(value == 1)
                    "brightness" -> driver.setBrightness(value)
                    else -> driver.setCct(value, driver.state.value.greenMagenta ?: 100)
                }
                result.put("message", "指令已下发")
            }
            else -> error("未知操作")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        result.put("message", e.localizedMessage ?: "指令失败")
    }
    result.put("lights", JSONArray().apply {
        drivers.forEach { driver ->
            val device = driver.device
            val state = driver.state.value
            put(JSONObject().put("id", device.id).put("name", device.name)
                .put("dim", device.supports(Capability.BRIGHTNESS)).put("cct", device.supports(Capability.CCT))
                .put("min", device.minKelvin).put("max", device.maxKelvin)
                .put("power", state.power.name).putOpt("brightness", state.brightness).putOpt("kelvin", state.kelvin))
        }
    })
    result.put("plans", JSONArray().apply { plans.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } })
    return result
}

/**
 * Wear Engine caps one message at 1 KB, so a reply goes out as "i/n\n<part>" pieces.
 * 300 UTF-16 chars stay ≤ 900 UTF-8 bytes; a surrogate pair is never split.
 */
internal fun watchChunks(text: String): List<ByteArray> {
    val parts = mutableListOf<String>()
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 300, text.length)
        if (end < text.length && text[end - 1].isHighSurrogate()) end--
        parts += text.substring(start, end)
        start = end
    }
    return parts.mapIndexed { i, part -> "$i/${parts.size}\n$part".toByteArray(Charsets.UTF_8) }
}
