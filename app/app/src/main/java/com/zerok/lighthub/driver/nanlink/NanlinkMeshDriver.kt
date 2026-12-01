package com.zerok.lighthub.driver.nanlink

import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.mesh.nordic.NordicMeshStack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * NANLINK lights, provisioned into LightHub's own SIG Mesh network.
 * Commands go through mesh vendor opcode 0xC1 as raw Feasy frames.
 */
class NanlinkMeshDriver(context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private val stack = NordicMeshStack.get(context)
    private val commands = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var wanted = false
    private var watcher: Job? = null
    private var recovery: Job? = null
    private var roll = 0
    private lateinit var protocol: NanlinkProtocol
    private var activeMode: Int? = null
    private var lastNonzeroPercent = 10
    private val _tint = MutableStateFlow(0)
    private val _effect = MutableStateFlow<NanlinkEffect?>(null)
    internal val tint = _tint.asStateFlow()
    internal val effect = _effect.asStateFlow()
    internal val wandChannel: Int?
        get() = if (::protocol.isInitialized && protocol.wandCctMode) protocol.channel else null

    // Last brightness / colour temperature sent to this lamp, shown again after an app restart.
    private val savedState = context.getSharedPreferences("lighthub_nanlink_state", Context.MODE_PRIVATE)

    init {
        savedState.getString(device.id, null)?.let(NanlinkSavedState::parse)?.let { saved ->
            lastNonzeroPercent = saved.lastNonzeroPercent
            _tint.value = saved.tint
            updateState {
                it.copy(brightness = saved.percent * 10, kelvin = saved.kelvin, power = powerFor(saved.percent))
            }
        }
        scope.launch {
            combine(state, _tint) { s, t ->
                NanlinkSavedState(
                    percent = s.brightness?.div(10) ?: return@combine null,
                    lastNonzeroPercent = lastNonzeroPercent,
                    kelvin = s.kelvin,
                    tint = t,
                )
            }.filterNotNull().distinctUntilChanged().collect {
                savedState.edit().putString(device.id, it.encode()).apply()
            }
        }
    }

    override suspend fun connect() {
        wanted = true
        recovery?.cancel()
        setConnection(ConnectionState.Connecting)
        try {
            open()
            setConnection(ConnectionState.Connected)
            watchLink()
        } catch (e: CancellationException) {
            // The caller's screen went away mid-connect; "connecting" would block every later retry.
            setConnection(ConnectionState.Disconnected)
            throw e
        } catch (e: Exception) {
            setConnection(ConnectionState.Failed(e.message ?: "连接失败"))
        }
    }

    override fun close() = scope.cancel()

    override suspend fun disconnect() {
        wanted = false
        recovery?.cancel()
        watcher?.cancel()
        stack.releaseProxy(this)
        setConnection(ConnectionState.Disconnected)
    }

    private suspend fun open() {
        if (device.address.isBlank()) throw BleUnavailableException("缺少蓝牙地址，请重新添加设备")
        val dst = device.meshAddress ?: throw BleUnavailableException("缺少 Mesh 地址，请在南光扫描页恢复")
        protocol = NanlinkProtocol.fromUuid(stack.connectNanlink(ble.device(device.address), dst))
        stack.acquireProxy(this)
        activeMode = null
    }

    /** Waits for the shared proxy link to drop while this light is in use, then reconnects. */
    private fun watchLink() {
        watcher?.cancel()
        watcher = scope.launch {
            stack.proxyConnected.first { !it }
            if (wanted) recover()
        }
    }

    /** Reconnects with the reference app's backoff; stays "connecting" until it gives up. */
    private fun recover() {
        recovery?.cancel()
        recovery = scope.launch {
            setConnection(ConnectionState.Connecting)
            var lastError: Exception? = null
            for (wait in RECOVERY_DELAYS_MS) {
                delay(wait)
                try {
                    open()
                    setConnection(ConnectionState.Connected)
                    watchLink()
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
            setConnection(ConnectionState.Failed(lastError?.message ?: "连接已断开"))
        }
    }

    override suspend fun setPower(on: Boolean) = commands.withLock {
        super.setPower(on)
        // NANLINK's dimmer toggle sends zero when off and the previous dim level when on.
        applyBrightness(if (on) lastNonzeroPercent else 0)
    }

    internal suspend fun fadePower(on: Boolean) = commands.withLock {
        super.setPower(on)
        check(protocol.wandCctMode)
        val percent = if (on) lastNonzeroPercent else 0
        send(NanlinkCmd.fade(nextRoll(), percent, 2, protocol))
        rememberBrightness(percent)
    }

    override suspend fun setBrightness(value: Int) = commands.withLock {
        super.setBrightness(value)
        applyBrightness((value + 5) / 10)
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) = commands.withLock {
        requireConnected()
        if (protocol.wandCctMode) {
            requireCapability(Capability.CCT)
            require(kelvin in 2700..7500 && greenMagenta in 0..200)
        } else {
            super.setCct(kelvin, greenMagenta)
        }
        if (protocol.wandCctMode && activeMode != NanlinkCmd.CCT) {
            selectCctMode(currentPercent(), kelvin, _tint.value)
        } else {
            send(NanlinkCmd.cct(nextRoll(), kelvin, protocol))
        }
        updateState { it.copy(kelvin = kelvin) }
    }

    internal suspend fun setTint(value: Int) = commands.withLock {
        requireConnected()
        check(protocol.wandCctMode)
        require(value in -150..150)
        if (activeMode == NanlinkCmd.CCT) {
            send(NanlinkCmd.tint(nextRoll(), value, protocol))
        } else {
            selectCctMode(currentPercent(), currentKelvin(), value)
        }
        _tint.value = value
    }

    override suspend fun setHsi(hue: Int, saturation: Int) = commands.withLock {
        requireConnected()
        check(protocol.wandCctMode)
        require(hue in 0..359 && saturation in 0..100)
        val percent = currentPercent()
        send(NanlinkCmd.hsi(nextRoll(), percent, hue, saturation, protocol))
        activeMode = NanlinkCmd.HSI
        rememberBrightness(percent)
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    internal suspend fun setWandEffect(effect: NanlinkEffect) =
        setWandEffect(effect, WandEffectSettings.defaults(effect))

    internal suspend fun setWandEffect(effect: NanlinkEffect, settings: WandEffectSettings) = commands.withLock {
        requireConnected()
        check(protocol.wandCctMode)
        val percent = currentPercent()
        send(NanlinkCmd.effect(nextRoll(), percent, effect, settings, protocol))
        activeMode = effect.mode
        _effect.value = effect
        rememberBrightness(percent)
        updateState { it.copy(mode = LightMode.EFFECTS) }
    }

    private suspend fun applyBrightness(percent: Int) {
        val mode = activeMode
        if (protocol.wandCctMode && mode == null) {
            selectCctMode(percent, currentKelvin(), _tint.value)
        } else {
            send(NanlinkCmd.brightness(nextRoll(), percent, protocol, mode ?: NanlinkCmd.CCT))
        }
        rememberBrightness(percent)
    }

    private fun rememberBrightness(percent: Int) {
        if (percent > 0) lastNonzeroPercent = percent
        updateState { it.copy(brightness = percent * 10, power = powerFor(percent)) }
    }

    private suspend fun selectCctMode(percent: Int, kelvin: Int, tint: Int) {
        send(NanlinkCmd.cctStandard(nextRoll(), percent, kelvin, protocol, tint))
        activeMode = NanlinkCmd.CCT
        rememberBrightness(percent)
        updateState { it.copy(kelvin = kelvin, mode = LightMode.CCT) }
    }

    private fun currentPercent(): Int = state.value.brightness?.div(10) ?: lastNonzeroPercent

    private fun currentKelvin(): Int = state.value.kelvin ?: 5600

    private fun powerFor(percent: Int): PowerState = if (percent > 0) PowerState.ON else PowerState.OFF

    private suspend fun send(payload: ByteArray) {
        val dst = device.meshAddress ?: throw BleUnavailableException("缺少 mesh 地址")
        stack.sendVendor(dst, payload)
    }

    private fun nextRoll(): Int = roll.also { roll = (roll + 1) % 8 }

    /** [kelvin] is null until a colour temperature was sent (stored as 0). */
    internal data class NanlinkSavedState(val percent: Int, val lastNonzeroPercent: Int, val kelvin: Int?, val tint: Int) {
        fun encode(): String = "$percent:$lastNonzeroPercent:${kelvin ?: 0}:$tint"

        companion object {
            fun parse(text: String): NanlinkSavedState? =
                text.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }
                    ?.let { (p, last, k, t) -> NanlinkSavedState(p, last, k.takeIf { it != 0 }, t) }
                    ?.takeIf {
                        it.percent in 0..100 && it.lastNonzeroPercent in 1..100 &&
                            (it.kelvin == null || it.kelvin in 1000..20000) && it.tint in -150..150
                    }
        }
    }

    private companion object {
        /** Reconnect delays after a dropped link, as in the reference app's fixture recovery. */
        val RECOVERY_DELAYS_MS = longArrayOf(150, 500, 1_200, 2_500, 5_000, 10_000)
    }
}
