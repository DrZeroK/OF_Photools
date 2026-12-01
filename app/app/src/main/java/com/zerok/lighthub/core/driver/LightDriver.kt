package com.zerok.lighthub.core.driver

import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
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

    /**
     * 一次下发「开关 + 亮度 / 色温 / 特效」，场景与快捷操作都走这里。
     *
     * 为什么不让调用方自己挨个调 setPower / setBrightness / setCct：
     * 单向广播（影器）只有一个广播集，换命令靠热更新广播数据，两条命令挨得太近时
     * 前一帧还没上空口就被下一帧顶掉了。快捷操作里连发「开灯 → 亮度 → 色温」，
     * 灯最后只执行了色温，亮度完全没反应 —— 就是把「这次要下发什么」整体交给驱动，
     * 由驱动决定并帧还是排节奏。
     *
     * 默认实现按顺序逐条下发；null 表示这次不改那一项。
     */
    suspend fun applySettings(power: Boolean, brightness: Int?, kelvin: Int?, effect: EffectType?) {
        if (!power) {
            setPower(false)
            return
        }
        setPower(true)
        brightness?.let { setBrightness(it.coerceIn(0, 1000)) }
        kelvin?.takeIf { device.supports(Capability.CCT) }?.let {
            setCct(it.coerceIn(device.minKelvin, device.maxKelvin), 100)
        }
        effect?.takeIf { device.supports(Capability.EFFECTS) }?.let { setEffect(it) }
    }

    /**
     * 把灯切到某个控制页对应的光输出（常亮 / 彩色 / 特效）。
     *
     * 影器这类单向广播协议里没有「当前页面」这一项：界面切页不等于灯切页，
     * 必须真的补发一帧白光 / HSI / 特效命令，灯才会从特效输出回到常亮。
     * 默认实现用现有 setter 重发一帧当前参数，页面即状态的驱动（LTF 状态帧等）可直接沿用。
     */
    suspend fun setMode(mode: LightMode) {
        when (mode) {
            LightMode.CCT -> if (device.supports(Capability.CCT)) {
                setCct(state.value.kelvin ?: device.maxKelvin, state.value.greenMagenta ?: 100)
            } else {
                state.value.brightness?.let { setBrightness(it) }
            }
            LightMode.HSI -> if (device.supports(Capability.HSI)) {
                setHsi(state.value.hue ?: 0, state.value.saturation ?: 100)
            }
            LightMode.EFFECTS -> state.value.effect?.let { setEffect(it) }
        }
    }

    /** Re-read the current state from the light, if the protocol supports it. */
    suspend fun refresh()

    /**
     * Releases the driver for good: cancels its background work. Call [disconnect] first.
     * [disconnect] alone must leave the driver reusable, because the repository reconnects the same instance.
     */
    fun close() = Unit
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
