package com.zerok.lighthub.driver.elfin

import android.annotation.SuppressLint
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.ParcelUuid
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 智能精灵 ELFIN 的 WFTX 手机广播驱动（单向，灯不回读）。
 *
 * 与 LYD MODE2 不同，WFTX 是**命令帧**而非全量状态帧：一帧只带一个 TAG，
 * 所以连续的多条命令要各自在空中停留 [FRAME_GAP_MILLIS] 再换下一帧。
 * [LightDevice.address] 存 PID（6 位十六进制，默认 2E2A00）。
 */
class ElfinBroadcastDriver(context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private var advertiser: BluetoothLeAdvertiser? = null
    private var advSet: AdvertisingSet? = null
    private var pendingStart: CancellableContinuation<Boolean>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val txLock = Mutex()
    private var idleStop: Job? = null
    private var pairJob: Job? = null
    private var seq = 0

    private val pid: Int = WftxFrame.pidFromHex(device.address) ?: WftxFrame.DEFAULT_PID

    // 对码时要连带广播当前状态，这里记住最后一次下发的值。
    private var on = true
    private var percent = 100
    private var kelvin = 4000

    val isPairing: Boolean get() = pairJob?.isActive == true

    private val setCallback = object : AdvertisingSetCallback() {
        override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
            if (status == ADVERTISE_SUCCESS) advSet = set
            pendingStart?.takeIf { it.isActive }?.resume(status == ADVERTISE_SUCCESS)
        }

        override fun onAdvertisingSetStopped(set: AdvertisingSet?) {
            advSet = null
        }
    }

    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            advertiser = ble.requireEnabled().bluetoothLeAdvertiser
                ?: throw BleUnavailableException("手机不支持 BLE 广播")
            setConnection(ConnectionState.Connected)
        } catch (e: Exception) {
            setConnection(ConnectionState.Failed(e.message ?: "连接失败"))
        }
    }

    // 仓库里的驱动会反复 connect/disconnect，所以这里不取消 scope，只停广播。
    override suspend fun disconnect() = stop()

    /** 一次性驱动（添加页的探针）用完调用，之后不可再用。 */
    fun shutdown() {
        stop()
        scope.cancel()
    }

    override fun close() = shutdown()

    private fun stop() {
        pairJob?.cancel()
        idleStop?.cancel()
        stopAdvertising()
        setConnection(ConnectionState.Disconnected)
    }

    // shortcut: UUID + Service Data 全放主广播（28 字节，在 legacy 31 字节内）；LightLink 把 Service Data
    // 放在扫描响应里。灯若只认扫描响应再拆开，需抓官方 App 空口确认。
    private fun advertiseData(frame: ByteArray): AdvertiseData =
        AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(WftxFrame.serviceUuid(frame)))
            .addServiceData(ParcelUuid(WftxFrame.serviceDataUuid(frame)), WftxFrame.serviceData(frame))
            .build()

    private fun nextSeq(): Int = seq.also { seq = (seq + 1) and 0xFF }

    /** 下发一帧并让它在空中至少停留 [FRAME_GAP_MILLIS]，下一帧排队等待。 */
    @SuppressLint("MissingPermission")
    private suspend fun send(build: (seq: Int) -> ByteArray) = txLock.withLock {
        val adv = advertiser ?: throw BleUnavailableException("未连接")
        val data = advertiseData(build(nextSeq()))
        val live = advSet
        if (live != null) {
            live.setAdvertisingData(data)
        } else {
            val params = AdvertisingSetParameters.Builder()
                .setLegacyMode(true)
                .setConnectable(false)
                .setScannable(false)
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
        delay(FRAME_GAP_MILLIS)
    }

    private fun armIdleStop() {
        idleStop?.cancel()
        idleStop = scope.launch {
            delay(HOLD_MILLIS)
            if (!isPairing) stopAdvertising()
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertising() {
        if (advSet != null) runCatching { advertiser?.stopAdvertisingSet(setCallback) }
        advSet = null
    }

    /**
     * 对码：灯断电再上电后的窗口内，循环广播「对码 + 开关 + 亮度 + 色温」（LightLink 每 300ms 一轮）。
     * 到 [durationMillis] 或 [stopPairing] 为止。
     */
    fun startPairing(durationMillis: Long = PAIR_MILLIS) {
        pairJob?.cancel()
        pairJob = scope.launch {
            val until = System.currentTimeMillis() + durationMillis
            while (isActive && System.currentTimeMillis() < until) {
                send { WftxFrame.pair(pid, it) }
                send { WftxFrame.power(pid, it, on) }
                send { WftxFrame.brightness(pid, it, percent) }
                send { WftxFrame.cct(pid, it, kelvin) }
            }
        }
    }

    fun stopPairing() {
        pairJob?.cancel()
        pairJob = null
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        this.on = on
        send { WftxFrame.power(pid, it, on) }
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        if (value == 0) return setPower(false)
        percent = (value / 10).coerceIn(1, 100)
        if (!on) {
            on = true
            send { WftxFrame.power(pid, it, true) }
        }
        send { WftxFrame.brightness(pid, it, percent) }
        updateState { it.copy(brightness = value, power = PowerState.ON) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        this.kelvin = kelvin
        send { WftxFrame.cct(pid, it, kelvin) }
        updateState { it.copy(kelvin = kelvin, mode = LightMode.CCT) }
    }

    override suspend fun refresh() = Unit

    companion object {
        /** 每帧在空中至少停留的时间：100ms 间隔下约 2 个广播事件。 */
        const val FRAME_GAP_MILLIS = 200L

        /** 最后一帧之后继续广播多久再停。 */
        const val HOLD_MILLIS = 1_600L

        const val PAIR_MILLIS = 30_000L

        /** 0.625ms 单位：160 → 100ms，与 LightLink 一致。 */
        const val ADV_INTERVAL_UNITS = 160
    }
}
