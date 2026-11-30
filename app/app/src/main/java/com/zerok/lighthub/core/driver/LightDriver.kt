package com.zerok.lighthub.core.driver

import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface LightDriver {
    val device: LightDevice

    val connectionState: StateFlow<ConnectionState>
    val state: StateFlow<LightState>

    suspend fun connect()
    suspend fun disconnect()

    suspend fun setPower(on: Boolean)
    /** @param value 0..1000 */
    suspend fun setBrightness(value: Int)
    /** @param greenMagenta 0..200, 100 = neutral */
    suspend fun setCct(kelvin: Int, greenMagenta: Int = 100)
    suspend fun setHsi(hue: Int, saturation: Int)
    suspend fun setFan(mode: FanMode)
    suspend fun setEffect(effect: EffectType)
    /**
     * 带亮度 / 速度下发特效（0..100）。影器特效帧带这两个参数；
     * 其它驱动默认退化成单参版本，忽略它们。
     */
    suspend fun setEffect(effect: EffectType, brightness: Int, speed: Int) = setEffect(effect)

    /** Re-read the current state from the light, if the protocol supports it. */
    suspend fun refresh()
}

abstract class BaseLightDriver(final override val device: LightDevice) : LightDriver {
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    private val _state = MutableStateFlow(LightState())

    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()
    override val state: StateFlow<LightState> = _state.asStateFlow()

    protected fun setConnection(connectionState: ConnectionState) {
        _connectionState.value = connectionState
    }

    protected fun updateState(transform: (LightState) -> LightState) {
        _state.value = transform(_state.value)
    }

    protected fun requireCapability(capability: Capability) {
        if (!device.supports(capability)) {
            throw UnsupportedOperationException("${device.name} does not support $capability")
        }
    }

    protected fun requireConnected() {
        check(_connectionState.value is ConnectionState.Connected) { "${device.name} is not connected" }
    }

    override suspend fun setPower(on: Boolean) {
        requireCapability(Capability.BRIGHTNESS)
        requireConnected()
    }

    override suspend fun setBrightness(value: Int) {
        requireCapability(Capability.BRIGHTNESS)
        require(value in 0..1000) { "brightness must be 0..1000" }
        requireConnected()
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        requireCapability(Capability.CCT)
        require(kelvin in device.minKelvin..device.maxKelvin) { "kelvin must be ${device.minKelvin}..${device.maxKelvin}" }
        require(greenMagenta in 0..200) { "greenMagenta must be 0..200" }
        requireConnected()
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        requireCapability(Capability.HSI)
        require(hue in 0..359 && saturation in 0..100) { "hue 0..359, saturation 0..100" }
        requireConnected()
    }

    override suspend fun setFan(mode: FanMode) {
        requireCapability(Capability.FAN)
        requireConnected()
    }

    override suspend fun setEffect(effect: EffectType) {
        requireCapability(Capability.EFFECTS)
        requireConnected()
    }

    override suspend fun refresh() = Unit
}
