package com.zerok.lighthub.driver.ltf

import android.annotation.SuppressLint
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.LydAddress
import com.zerok.lighthub.core.model.PowerState
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 轻装时代 / 利亚迪 LTF「MODE2 遥控广播」驱动。
 *
 * 与 MODE1（[LtfDriver] 的 GATT 直连）完全不同：MODE2 不需要扫描、配对或连接，
 * 手机直接以 `0xFFFF` 厂商数据广播 [LydFrame] 的全量状态帧，灯按 CH + 分组匹配。
 * 灯不回读状态，界面只能乐观更新。
 *
 * 实现要点（沿用影器 GCSync 验证过的 [AdvertisingSet] 热更新）：
 * - 建一次广播集，之后只调 `setAdvertisingData` 换帧，不反复 stop/start；
 * - legacy、connectable + scannable、100ms 间隔，控制器自动按间隔重复播发；
 * - 每次状态变化后维持 [HOLD_MILLIS]（竞品的 1.6s 重放窗口）再停，避免长期占用广播信道，
 *   连续拖动亮度时窗口会自动续期。
 */
class LydBroadcastDriver(private val context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private var advertiser: BluetoothLeAdvertiser? = null
    private var advSet: AdvertisingSet? = null
    private var pendingStart: CancellableContinuation<Boolean>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var idleStop: Job? = null

    /** MODE2 设备必定带 CH/Gr；没有就说明建库时走错了分支。 */
    private val address: LydAddress = requireNotNull(device.lydAddress) {
        "MODE2 设备缺少 CH / 分组"
    }

    /** 全量状态：MODE2 每次广播都要把电源 / 亮度 / 模式 / 颜色一起带上。 */
    private var snapshot = LydFrame.State()

    private val setCallback = object : AdvertisingSetCallback() {
        override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
            if (status == ADVERTISE_SUCCESS) advSet = set
            pendingStart?.takeIf { it.isActive }?.resume(status == ADVERTISE_SUCCESS)
        }

        override fun onAdvertisingSetStopped(set: AdvertisingSet?) {
            advSet = null
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val adapter = ble.requireEnabled()
            advertiser = adapter.bluetoothLeAdvertiser
                ?: throw BleUnavailableException("手机不支持 BLE 广播")
            // 广播不需要真的连上灯，标记已连接即可；广播集在第一次下发时才创建。
            setConnection(ConnectionState.Connected)
        } catch (e: Exception) {
            setConnection(ConnectionState.Failed(e.message ?: "连接失败"))
        }
    }

    // 仓库里的驱动会反复 connect/disconnect：只停广播、不取消 scope，否则重连后自动停广播的计时永远不会触发。
    override suspend fun disconnect() = stop()

    /** 同步停广播并作废驱动；仓库替换驱动、界面 onDispose 时直接调用。 */
    fun shutdown() {
        stop()
        scope.cancel()
    }

    override fun close() = shutdown()

    private fun stop() {
        idleStop?.cancel()
        idleStop = null
        stopAdvertising()
        setConnection(ConnectionState.Disconnected)
    }

    private fun advertiseData(frame: ByteArray): AdvertiseData =
        AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(LydFrame.MANUFACTURER_ID, frame)
            .build()

    /** 下发当前全量状态帧，并续期广播窗口。 */
    @SuppressLint("MissingPermission")
    private suspend fun send(mutate: LydFrame.State.() -> LydFrame.State) {
        snapshot = snapshot.mutate()
        val adv = advertiser ?: throw BleUnavailableException("未连接")
        val data = advertiseData(LydFrame.encode(address, snapshot))
        val live = advSet
        if (live != null) {
            try {
                live.setAdvertisingData(data)
            } catch (e: IllegalArgumentException) {
                throw BleUnavailableException("广播数据超长：${e.message}")
            }
        } else {
            val params = AdvertisingSetParameters.Builder()
                .setLegacyMode(true)
                .setConnectable(true)
                .setScannable(true)
                // 100ms 间隔，与影器广播 / 竞品 LOW_LATENCY 一致。
                .setInterval(ADV_INTERVAL_UNITS)
                .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                .build()
            val ok = withTimeoutOrNull(3_000) {
                suspendCancellableCoroutine { cont ->
                    pendingStart = cont
                    adv.startAdvertisingSet(params, data, null, null, null, setCallback)
                }
            } ?: false
            if (!ok) throw BleUnavailableException("广播启动失败（请检查附近设备权限）")
        }
        armIdleStop()
    }

    private fun armIdleStop() {
        idleStop?.cancel()
        idleStop = scope.launch {
            delay(HOLD_MILLIS)
            stopAdvertising()
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertising() {
        if (advSet != null) runCatching { advertiser?.stopAdvertisingSet(setCallback) }
        advSet = null
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send { copy(power = on) }
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        val percent = (value / 10).coerceIn(0, 100)
        send { copy(brightness = percent, power = value > 0) }
        updateState {
            it.copy(brightness = value, power = if (value > 0) PowerState.ON else PowerState.OFF)
        }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        send { copy(mode = LydFrame.Mode.CCT, kelvin = kelvin) }
        updateState { it.copy(kelvin = kelvin, mode = LightMode.CCT) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        send { copy(mode = LydFrame.Mode.HSI, hue = hue, saturation = saturation) }
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    override suspend fun setEffect(effect: EffectType) {
        super.setEffect(effect)
        send { copy(mode = LydFrame.Mode.FX, effect = effect) }
        updateState { it.copy(mode = LightMode.EFFECTS, effect = effect) }
    }

    override suspend fun refresh() = Unit

    companion object {
        /** 状态变化后的广播保持窗口：竞品 lyd.js 的 replayWindowMs = 1600。 */
        const val HOLD_MILLIS = 1_600L

        /** 广播间隔，单位 0.625ms：160 → 100ms。 */
        const val ADV_INTERVAL_UNITS = 160
    }
}
