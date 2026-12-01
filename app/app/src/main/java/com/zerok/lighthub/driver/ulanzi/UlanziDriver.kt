package com.zerok.lighthub.driver.ulanzi

import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.ble.GattSession
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 优篮子 Ulanzi 常亮灯（GATT FFF0 / 写 FFF2 / 通知 FFF1）。
 *
 * 连上后先发 `FF A1 01 30 30 AA` 读状态，回包里的色温范围、是否支持 tint、
 * 亮度上限都用来校正本地能力；控制帧按 UlanziFrame 逐条下发。
 */
class UlanziDriver(context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var session: GattSession? = null
    private var listeners: Job? = null
    private var pending = ByteArray(0)
    private var mode: Int = UlanziFrame.MODE_CCT

    var debugMac: String? = null

    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val remote = debugMac?.let { ble.device(it) }
                ?: ble.scanByName(listOf(UlanziFrame.NAME_TOKEN), device.address.takeIf { it.isNotBlank() }, 30_000)
            val s = ble.connect(remote, SERVICE_UUID, WRITE_UUID, NOTIFY_UUID)
            s.enableNotifications()
            session = s
            listeners = scope.launch {
                launch { s.notifications.collect { onNotification(it) } }
                launch { s.disconnected.collect { setConnection(ConnectionState.Disconnected) } }
            }
            setConnection(ConnectionState.Connected)
            s.writeNoResponse(UlanziFrame.query())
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
        s.writeNoResponse(frame)
    }

    private suspend fun sendAll(frames: List<ByteArray>) {
        frames.forEach {
            send(it)
            delay(FRAME_GAP_MS)
        }
    }

    private fun onNotification(bytes: ByteArray) {
        pending += bytes
        while (pending.size >= 3) {
            val start = pending.indexOfFirst { it == 0xFF.toByte() }
            if (start < 0) {
                pending = ByteArray(0)
                return
            }
            if (start > 0) pending = pending.copyOfRange(start, pending.size)
            if (pending.size < 3) return
            if (pending[1] != 0xB1.toByte()) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            val length = pending[2].toInt() and 0xFF
            if (length < 19) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            if (pending.size < length) return
            UlanziFrame.parseStatus(pending.copyOfRange(0, length))?.let(::applyStatus)
            pending = pending.copyOfRange(length, pending.size)
        }
    }

    private fun applyStatus(status: UlanziStatus) {
        status.mode?.let { mode = it }
        updateState { current ->
            current.copy(
                power = if (status.power) PowerState.ON else PowerState.OFF,
                brightness = status.brightness?.times(10) ?: current.brightness,
                kelvin = status.kelvin ?: current.kelvin,
                hue = status.hue ?: current.hue,
                saturation = status.saturation ?: current.saturation,
                greenMagenta = status.tint?.plus(100) ?: current.greenMagenta,
                mode = when (status.mode) {
                    UlanziFrame.MODE_HSI -> LightMode.HSI
                    UlanziFrame.MODE_CCT -> LightMode.CCT
                    null -> current.mode
                    else -> LightMode.EFFECTS
                },
            )
        }
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        sendAll(listOf(UlanziFrame.power(on)))
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        val frames = mutableListOf<ByteArray>()
        if (mode != UlanziFrame.MODE_CCT && mode != UlanziFrame.MODE_HSI) {
            mode = UlanziFrame.MODE_CCT
            frames += UlanziFrame.mode(UlanziFrame.MODE_CCT)
        }
        frames += UlanziFrame.brightness(value / 10)
        sendAll(frames)
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        val frames = mutableListOf<ByteArray>()
        if (mode != UlanziFrame.MODE_CCT) {
            mode = UlanziFrame.MODE_CCT
            frames += UlanziFrame.mode(UlanziFrame.MODE_CCT)
        }
        frames += UlanziFrame.cct(kelvin)
        val tint = greenMagenta - 100
        if (tint != 0 || device.supports(Capability.GM)) {
            frames += UlanziFrame.tint(tint)
        }
        frames += UlanziFrame.brightness((state.value.brightness ?: 1000) / 10)
        sendAll(frames)
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta, mode = LightMode.CCT) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        val frames = mutableListOf<ByteArray>()
        if (mode != UlanziFrame.MODE_HSI) {
            mode = UlanziFrame.MODE_HSI
            frames += UlanziFrame.mode(UlanziFrame.MODE_HSI)
        }
        frames += UlanziFrame.hsi(hue, saturation)
        frames += UlanziFrame.brightness((state.value.brightness ?: 1000) / 10)
        sendAll(frames)
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    override suspend fun refresh() {
        send(UlanziFrame.query())
    }

    private companion object {
        const val FRAME_GAP_MS = 60L
        val SERVICE_UUID: java.util.UUID = java.util.UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
        val WRITE_UUID: java.util.UUID = java.util.UUID.fromString("0000fff2-0000-1000-8000-00805f9b34fb")
        val NOTIFY_UUID: java.util.UUID = java.util.UUID.fromString("0000fff1-0000-1000-8000-00805f9b34fb")
    }
}
