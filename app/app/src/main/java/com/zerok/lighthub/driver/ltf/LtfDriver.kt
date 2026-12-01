package com.zerok.lighthub.driver.ltf

import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.ble.GattSession
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 轻装时代 lamps over a direct GATT link (FFF0 / FFF3 write / FFF4 notify). */
class LtfDriver(context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var session: GattSession? = null
    private var listeners: Job? = null

    private var last = LtfFrame.Snapshot(
        mode = LtfFrame.MODE_CCT, modsub = 1, brightness = 50, kelvin = 5600,
        hue = 0, saturation = 0, flashmod = 0, tnum = 100, freq = 0,
    )

    /** Last non-zero mode, restored when powering back on. */
    private var activeMode = LtfFrame.MODE_CCT

    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val remote = ble.scanByName(LtfFrame.NAME_PREFIXES, device.address.takeIf { it.isNotBlank() }, timeoutMs = 30_000)
            android.util.Log.i(TAG, "found ${remote.name} ${remote.address}")
            val s = ble.connect(remote, LtfFrame.SERVICE_UUID, LtfFrame.WRITE_UUID, LtfFrame.NOTIFY_UUID)
            s.enableNotifications()
            session = s
            listeners = scope.launch {
                launch { s.notifications.collect { onFrame(it) } }
                launch { s.disconnected.collect { setConnection(ConnectionState.Disconnected) } }
            }
            setConnection(ConnectionState.Connected)
        } catch (e: Exception) {
            session?.close()
            session = null
            setConnection(ConnectionState.Failed(e.message ?: "连接失败"))
        }
    }

    override fun close() = scope.cancel()

    override suspend fun disconnect() {
        listeners?.cancel()
        session?.close()
        session = null
        setConnection(ConnectionState.Disconnected)
    }

    private suspend fun send(frame: ByteArray) {
        val s = session ?: throw BleUnavailableException("未连接")
        android.util.Log.i(TAG, "write " + frame.joinToString(" ") { "%02X".format(it) })
        s.writeNoResponse(frame)
    }

    private fun onFrame(bytes: ByteArray) {
        android.util.Log.i(TAG, "notify " + bytes.joinToString(" ") { "%02X".format(it) })
        val snapshot = LtfFrame.parse(bytes) ?: return
        if (snapshot.mode == 5) return
        last = snapshot
        if (snapshot.mode in 1..4) activeMode = snapshot.mode
        val mode = when (snapshot.mode) {
            LtfFrame.MODE_CCT -> LightMode.CCT
            LtfFrame.MODE_HSI -> LightMode.HSI
            LtfFrame.MODE_EFFECTS -> LightMode.EFFECTS
            else -> null
        }
        updateState {
            it.copy(
                power = if (snapshot.mode > 0) PowerState.ON else PowerState.OFF,
                brightness = snapshot.brightness * 10,
                kelvin = snapshot.kelvin.coerceIn(device.minKelvin, device.maxKelvin),
                hue = snapshot.hue,
                saturation = snapshot.saturation,
                mode = mode ?: it.mode,
                effect = if (snapshot.mode == LtfFrame.MODE_EFFECTS) {
                    LtfFrame.effectFromModsub(snapshot.modsub) ?: it.effect
                } else it.effect,
            )
        }
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send(LtfFrame.stateFrame(last, mode = if (on) activeMode else LtfFrame.MODE_OFF))
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        // This firmware applies brightness from the state frame's P byte; the 0xAA 01 02 LIGHT
        // frame is acknowledged but ignored in CCT mode (verified on the 150W).
        // brightnessFrame 保证不会下发 "开机 + P=0"（会触发电源保护重启）。
        send(LtfFrame.brightnessFrame(last, value, activeMode))
        if (value > 0) {
            last = last.copy(brightness = ((value + 5) / 10).coerceIn(1, 100))
        }
        updateState {
            it.copy(
                brightness = value,
                power = if (value <= 0) PowerState.OFF else PowerState.ON,
            )
        }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        last = last.copy(kelvin = kelvin)
        activeMode = LtfFrame.MODE_CCT
        send(LtfFrame.stateFrame(last, mode = if (last.mode > 0) LtfFrame.MODE_CCT else LtfFrame.MODE_OFF))
        updateState { it.copy(kelvin = kelvin, mode = LightMode.CCT) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        last = last.copy(hue = hue, saturation = saturation)
        activeMode = LtfFrame.MODE_HSI
        send(LtfFrame.stateFrame(last, mode = if (last.mode > 0) LtfFrame.MODE_HSI else LtfFrame.MODE_OFF))
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    override suspend fun setEffect(effect: EffectType) {
        super.setEffect(effect)
        last = last.copy(modsub = LtfFrame.effectModsub(effect))
        activeMode = LtfFrame.MODE_EFFECTS
        send(LtfFrame.stateFrame(last, mode = if (last.mode > 0) LtfFrame.MODE_EFFECTS else LtfFrame.MODE_OFF))
        updateState { it.copy(mode = LightMode.EFFECTS, effect = effect) }
    }

    private companion object {
        const val TAG = "LightHub"
    }
}
