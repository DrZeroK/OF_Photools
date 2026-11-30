package com.zerok.lighthub.driver.gcsync

import android.annotation.SuppressLint
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.PowerState
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * GCSync lights are driven purely by BLE advertising: the phone is the peripheral and
 * every command is one legacy advertising packet. Nothing to "connect" to.
 */
class GcsyncDriver(private val context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private var advertiser: BluetoothLeAdvertiser? = null
    private var address = ByteArray(6)
    private var group = 0
    private var seq = 0
    private var pendingStart: CancellableContinuation<Boolean>? = null

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            pendingStart?.takeIf { it.isActive }?.resume(true)
        }

        override fun onStartFailure(errorCode: Int) {
            pendingStart?.takeIf { it.isActive }?.resume(false)
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val adapter = ble.requireEnabled()
            address = device.address.takeIf { it.isNotBlank() }?.let(GcsyncFrame::addressFromHex)
                ?: throw BleUnavailableException("请先在设备目录中填写 GCSync 灯地址")
            advertiser = adapter.bluetoothLeAdvertiser ?: throw BleUnavailableException("手机不支持 BLE 广播")
            setConnection(ConnectionState.Connected)
        } catch (e: Exception) {
            setConnection(ConnectionState.Failed(e.message ?: "连接失败"))
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun disconnect() {
        advertiser?.stopAdvertising(advertiseCallback)
        setConnection(ConnectionState.Disconnected)
    }

    @SuppressLint("MissingPermission")
    private suspend fun advertise(frame: ByteArray) {
        val adv = advertiser ?: throw BleUnavailableException("未连接")
        adv.stopAdvertising(advertiseCallback)
        delay(60)
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeTxPowerLevel(false)
            .setIncludeDeviceName(false)
            .addManufacturerData(GcsyncFrame.MANUFACTURER_ID, frame)
            .build()
        val started = withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine { cont ->
                pendingStart = cont
                adv.startAdvertising(settings, data, advertiseCallback)
            }
        } ?: false
        if (!started) throw BleUnavailableException("广播启动失败")
        seq = (seq + 1) and 0xFF
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        advertise(if (on) GcsyncFrame.on(seq, address, group) else GcsyncFrame.off(seq, address, group))
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        val percent = value / 10
        advertise(GcsyncFrame.brightness(seq, address, group, percent))
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        advertise(GcsyncFrame.cct(seq, address, group, kelvin))
        updateState { it.copy(kelvin = kelvin) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        val brightness = state.value.brightness?.div(10) ?: 100
        advertise(GcsyncFrame.hsi(seq, address, group, hue, saturation, brightness))
        updateState { it.copy(hue = hue, saturation = saturation) }
    }

    override suspend fun setFan(mode: FanMode) {
        super.setFan(mode)
        throw UnsupportedOperationException("GCSync 风扇命令参数尚未验证")
    }

    override suspend fun refresh() = Unit
}
