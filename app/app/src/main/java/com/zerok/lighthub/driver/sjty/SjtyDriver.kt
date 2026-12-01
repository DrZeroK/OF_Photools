package com.zerok.lighthub.driver.sjty

import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.ble.GattSession
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.PowerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** LEDLYD / BSC Link lights over a direct GATT connection (FFF0 / FFF1 notify / FFF2 write). */
class SjtyDriver(context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var session: GattSession? = null
    private var listeners: Job? = null

    /** Debug: when set, skip scanning and connect straight to this MAC. */
    var debugMac: String? = null
    var debugWriteUuid: String? = null
    var debugNotifyUuid: String? = null

    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val remote = debugMac?.let { ble.device(it) }
                ?: ble.scanByName(SjtyFrame.NAME_TOKENS, device.address.takeIf { it.isNotBlank() }, timeoutMs = 30_000)
            android.util.Log.i(TAG, "found ${remote.name} ${remote.address}")
            val s = ble.connect(
                remote,
                SjtyFrame.SERVICE_UUID,
                debugWriteUuid?.let { java.util.UUID.fromString(it) } ?: SjtyFrame.WRITE_UUID,
                debugNotifyUuid?.let { java.util.UUID.fromString(it) } ?: SjtyFrame.NOTIFY_UUID,
            )
            s.enableNotifications()
            session = s
            listeners = scope.launch {
                launch { s.notifications.collect { onNotification(it) } }
                launch { s.disconnected.collect { setConnection(ConnectionState.Disconnected) } }
            }
            setConnection(ConnectionState.Connected)
            send(SjtyFrame.query())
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
        delay(100)
        s.writeNoResponse(frame)
    }

    private fun onNotification(bytes: ByteArray) {
        // Reply layout (CC cmd ... FF) is not decoded yet; kept for protocol verification.
        android.util.Log.i(TAG, "notify " + bytes.joinToString(" ") { "%02X".format(it) })
    }

    private companion object {
        const val TAG = "LightHub"
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send(SjtyFrame.power(on))
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        send(SjtyFrame.brightness(value / 10))
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        val span = (device.maxKelvin - device.minKelvin).coerceAtLeast(1)
        val progress = (kelvin - device.minKelvin) * 100 / span
        send(SjtyFrame.cct(progress))
        send(SjtyFrame.greenMagenta(greenMagenta - 100))
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta) }
    }

    override suspend fun refresh() {
        session?.let { send(SjtyFrame.query()) }
    }
}
