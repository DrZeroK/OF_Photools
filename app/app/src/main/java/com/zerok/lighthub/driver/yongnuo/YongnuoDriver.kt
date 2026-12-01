package com.zerok.lighthub.driver.yongnuo

import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.ble.GattSession
import com.zerok.lighthub.core.driver.BaseLightDriver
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
 * 永诺 Yongnuo 常亮灯（GATT，Service `f000aa60`，写 `f000aa63`，通知 `f000aa61`）。
 *
 * 通道号（灯身显示的 CH）由连上后的 `AE 23` 回包给出，同时拿到产品码判断是否支持 0.1% 亮度。
 */
class YongnuoDriver(context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var session: GattSession? = null
    private var listeners: Job? = null
    private var pending = ByteArray(0)

    private var channel = 1
    private var decimal = false
    private var mode: LightMode = LightMode.CCT

    var debugMac: String? = null

    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val remote = debugMac?.let { ble.device(it) }
                ?: ble.scanByName(listOf(YongnuoFrame.NAME_TOKEN, "YN"), device.address.takeIf { it.isNotBlank() }, 30_000)
            val s = ble.connect(remote, SERVICE_UUID, WRITE_UUID, NOTIFY_UUID)
            s.enableNotifications()
            session = s
            listeners = scope.launch {
                launch { s.notifications.collect { onNotification(it) } }
                launch { s.disconnected.collect { setConnection(ConnectionState.Disconnected) } }
            }
            setConnection(ConnectionState.Connected)
            s.writeNoResponse(YongnuoFrame.query())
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

    private suspend fun send(vararg frames: ByteArray) {
        val s = session ?: throw BleUnavailableException("未连接")
        frames.forEach {
            s.writeNoResponse(it)
            delay(FRAME_GAP_MS)
        }
    }

    private fun onNotification(bytes: ByteArray) {
        pending += bytes
        while (pending.size >= 7) {
            val start = pending.indexOfFirst { it == 0xAE.toByte() }
            if (start < 0) {
                pending = ByteArray(0)
                return
            }
            if (start > 0) pending = pending.copyOfRange(start, pending.size)
            if (pending.size < 3) return
            val length = pending[2].toInt() and 0xFF
            if (pending[1] != 0x23.toByte() || length < 7) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            if (pending.size < length) return
            YongnuoFrame.parseStatus(pending.copyOfRange(0, length))?.let {
                channel = it.channel
                decimal = it.productCode in YONGNUO_DECIMAL_PRODUCTS
            }
            pending = pending.copyOfRange(length, pending.size)
        }
    }

    private fun brightnessFields(value: Int): Triple<Int, Int, Int> {
        val tenths = if (decimal) value.coerceIn(0, 1000) else (value.coerceIn(0, 1000) / 10) * 10
        val percent = if (decimal) tenths / 10 else tenths / 10
        return Triple(percent, tenths % 10, tenths)
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send(YongnuoFrame.power(channel, on))
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        val (percent, tenths, _) = brightnessFields(value)
        val kelvin = state.value.kelvin ?: device.maxKelvin
        val frame = if (mode == LightMode.HSI) {
            YongnuoFrame.hsi(channel, state.value.hue ?: 0, state.value.saturation ?: 0, percent)
        } else {
            YongnuoFrame.cct(channel, kelvin, percent, tenths, decimal)
        }
        send(frame)
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        val (percent, tenths, _) = brightnessFields(state.value.brightness ?: 1000)
        val frames = mutableListOf(YongnuoFrame.cct(channel, kelvin, percent, tenths, decimal))
        val correction = (greenMagenta - 100).coerceIn(-10, 10)
        if (correction != 0) frames += YongnuoFrame.tint(channel, correction)
        send(*frames.toTypedArray())
        mode = LightMode.CCT
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta, mode = LightMode.CCT) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        val (percent, _, _) = brightnessFields(state.value.brightness ?: 1000)
        send(YongnuoFrame.hsi(channel, hue, saturation, percent))
        mode = LightMode.HSI
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    override suspend fun refresh() {
        send(YongnuoFrame.query())
    }

    private companion object {
        const val FRAME_GAP_MS = 80L
        val SERVICE_UUID: java.util.UUID = java.util.UUID.fromString("f000aa60-0451-4000-b000-000000000000")
        val WRITE_UUID: java.util.UUID = java.util.UUID.fromString("f000aa63-0451-4000-b000-000000000000")
        val NOTIFY_UUID: java.util.UUID = java.util.UUID.fromString("f000aa61-0451-4000-b000-000000000000")
    }
}
