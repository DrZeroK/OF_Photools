package com.zerok.lighthub.core.driver

import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [LightDriver.applySettings] 的默认实现：场景 / 快捷操作一次下发时，
 * 顺序、null 跳过、能力过滤都要对 —— 影器驱动是覆写版，其它品牌全靠这份默认实现。
 */
class ApplySettingsTest {
    private class RecordingDriver(override val device: LightDevice) : LightDriver {
        val calls = mutableListOf<String>()
        override val connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connected)
        override val state = MutableStateFlow(LightState())

        override suspend fun connect() { calls += "connect" }
        override suspend fun disconnect() { calls += "disconnect" }
        override suspend fun setPower(on: Boolean) { calls += "power=$on" }
        override suspend fun setBrightness(value: Int) { calls += "brightness=$value" }
        override suspend fun setCct(kelvin: Int, greenMagenta: Int) { calls += "cct=$kelvin" }
        override suspend fun setHsi(hue: Int, saturation: Int) { calls += "hsi" }
        override suspend fun setFan(mode: FanMode) { calls += "fan" }
        override suspend fun setEffect(effect: EffectType) { calls += "effect=${effect.name}" }
        override suspend fun refresh() = Unit
    }

    private fun device(vararg capabilities: Capability) = LightDevice(
        id = "dev",
        name = "测试灯",
        brand = Brand.LTF,
        address = "AA:BB:CC:DD:EE:FF",
        capabilities = capabilities.toSet(),
        minKelvin = 2700,
        maxKelvin = 6500,
    )

    @Test
    fun powerOffOnlySendsOff() = runBlocking {
        val driver = RecordingDriver(device(Capability.BRIGHTNESS, Capability.CCT))
        driver.applySettings(power = false, brightness = 500, kelvin = 4300, effect = null)
        assertEquals(listOf("power=false"), driver.calls)
    }

    @Test
    fun fullActionRunsInOrder() = runBlocking {
        val driver = RecordingDriver(device(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS))
        driver.applySettings(power = true, brightness = 550, kelvin = 4300, effect = EffectType.TV_SCREEN)
        assertEquals(
            listOf("power=true", "brightness=550", "cct=4300", "effect=TV_SCREEN"),
            driver.calls,
        )
    }

    @Test
    fun nullParametersAreSkipped() = runBlocking {
        val driver = RecordingDriver(device(Capability.BRIGHTNESS, Capability.CCT))
        driver.applySettings(power = true, brightness = null, kelvin = null, effect = null)
        assertEquals(listOf("power=true"), driver.calls)
    }

    @Test
    fun unsupportedCapabilitiesAreDropped() = runBlocking {
        // 单色温灯：不支持 CCT / 特效，只该收到亮度
        val driver = RecordingDriver(device(Capability.BRIGHTNESS))
        driver.applySettings(power = true, brightness = 300, kelvin = 5600, effect = EffectType.TV_SCREEN)
        assertEquals(listOf("power=true", "brightness=300"), driver.calls)
    }

    @Test
    fun outOfRangeValuesAreClamped() = runBlocking {
        val driver = RecordingDriver(device(Capability.BRIGHTNESS, Capability.CCT))
        driver.applySettings(power = true, brightness = 2_000, kelvin = 9_000, effect = null)
        assertEquals(listOf("power=true", "brightness=1000", "cct=6500"), driver.calls)
    }
}
