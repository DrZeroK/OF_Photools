package com.zerok.lighthub.driver.gcsync

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.FanMode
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * GCSync 灯没有连接过程：手机作为 BLE 外设，用 23 字节广播包（Flags + 0x004E 厂商数据）单向下发。
 *
 * 实现要点（与官方 App 抓包一致）：
 * - 用 [AdvertisingSet] 建一次广播集，之后只调 `setAdvertisingData` 热更新，不再 stop/start，
 *   避免连续拖动亮度时被系统限流或丢帧；
 * - legacy 广播、connectable + scannable、100ms 间隔（官方 0x2036 里是 160~210 × 0.625ms）；
 * - 控制器会按间隔自动重发同一帧，直到下一帧替换，因此不需要自己写重发循环。
 *
 * 这是纯单向协议，灯不回任何状态，界面只能乐观更新。
 */
class GcsyncDriver(private val context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private var advertiser: BluetoothLeAdvertiser? = null
    private var advSet: AdvertisingSet? = null
    private var address = ByteArray(3)
    private var group = GcsyncFrame.GROUP_DEFAULT
    private var seq = 1
    private var pendingStart: CancellableContinuation<Boolean>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var idleStop: Job? = null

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
            address = device.address.takeIf { it.isNotBlank() }?.let(GcsyncFrame::addressFromHex)
                ?: throw BleUnavailableException("请先填写 GCSync 灯地址（6 位十六进制）")
            advertiser = adapter.bluetoothLeAdvertiser ?: throw BleUnavailableException("手机不支持 BLE 广播")
            setConnection(ConnectionState.Connected)
            // 广播集在第一条命令时才真正创建，避免连接即开始耗电
        } catch (e: Exception) {
            setConnection(ConnectionState.Failed(e.message ?: "连接失败"))
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun disconnect() = shutdown()

    /** 同步版本，供界面在 onDispose / 点击回调里直接调用。 */
    @SuppressLint("MissingPermission")
    fun shutdown() {
        idleStop?.cancel()
        idleStop = null
        stopAdvertising()
        scope.cancel()
        setConnection(ConnectionState.Disconnected)
    }

    private fun advertiseData(frame: ByteArray): AdvertiseData =
        AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(GcsyncFrame.MANUFACTURER_ID, frame)
            .build()

    /**
     * 下发一帧：启动广播集（或热更新），由控制器按 100ms 间隔重复播发，
     * 空闲 [hold] 毫秒后自动停掉广播集 —— 与官方 App 一致（每条命令只占用 1 秒左右，不长期占用）。
     * @param advance 是否推进 seq；重复广播同一帧（如绑定）时传 false。
     */
    @SuppressLint("MissingPermission")
    private suspend fun send(frame: ByteArray, advance: Boolean = true, hold: Long = HOLD_MILLIS) {
        val adv = advertiser ?: throw BleUnavailableException("未连接")
        val data = advertiseData(frame)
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
                // 官方 0x2036 参数里是 min=0x00A0 / max=0x00D2，即 100~131.25ms。
                // 注意 Android 的 INTERVAL_HIGH 常量是 1600(=1s)，千万别用。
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
        if (advance) seq = if (seq >= 0xFF) 1 else seq + 1
        if (hold > 0) armIdleStop(hold)
    }

    /** 到点自动停广播，避免像以前那样一直占着广播信道。 */
    private fun armIdleStop(hold: Long) {
        idleStop?.cancel()
        idleStop = scope.launch {
            delay(hold)
            stopAdvertising()
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertising() {
        if (advSet != null) runCatching { advertiser?.stopAdvertisingSet(setCallback) }
        advSet = null
    }

    /**
     * 开始广播绑定帧。
     *
     * 官方 App 点「配对」后会一直挂着这条广播（实测杀掉 App 才停），因为灯的配对窗口
     * 只有通电后 10 秒，需要边广播边等用户上电。这里同样保持常开，由界面控制何时停止。
     */
    suspend fun bindStart() {
        send(GcsyncFrame.bind(seq, address, group), advance = false, hold = 0)
    }

    /** 停止绑定广播。 */
    fun bindStop() {
        idleStop?.cancel()
        idleStop = null
        stopAdvertising()
        seq = if (seq >= 0xFF) 1 else seq + 1
    }

    /**
     * 解绑（cmd 0x11，参数与绑定对称，已抓包确认）。
     *
     * 和绑定一样，灯只在通电后的 10 秒窗口内接收解绑帧，所以这里等待广播播完再返回，
     * 由调用方保证「灯刚上电」这个前提。
     */
    suspend fun unbind(holdMillis: Long = 2_500) {
        // send() 默认 advance=true 已推进 seq，这里不再重复自增
        send(GcsyncFrame.unbind(seq, address, group), hold = holdMillis)
        delay(holdMillis)
        stopAdvertising()
        idleStop?.cancel()
        idleStop = null
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send(if (on) GcsyncFrame.on(seq, address, group) else GcsyncFrame.off(seq, address, group))
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        val percent = (value / 10).coerceIn(0, 100)
        send(GcsyncFrame.brightness(seq, address, group, percent))
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        send(GcsyncFrame.cct(seq, address, group, kelvin))
        updateState { it.copy(kelvin = kelvin) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        val brightness = state.value.brightness?.div(10) ?: 100
        send(GcsyncFrame.hsi(seq, address, group, hue, saturation, brightness))
        updateState { it.copy(hue = hue, saturation = saturation) }
    }

    /**
     * 直接按官方编号发特效帧：1..12 走 [GcsyncFrame.fx]（cmd A0），
     * 21..24 走 [GcsyncFrame.fxColor]（cmd B0，仅彩色灯）。
     */
    suspend fun setFx(index: Int, brightness: Int = 100, speed: Int = 100) {
        val frame = if (index in 21..24) {
            GcsyncFrame.fxColor(seq, address, group, index, brightness, speed)
        } else {
            GcsyncFrame.fx(seq, address, group, index, brightness, speed)
        }
        send(frame)
    }

    override suspend fun setEffect(effect: EffectType) =
        setFxParams(
            effect,
            state.value.brightness?.div(10) ?: 100,
            100,
            state.value.kelvin ?: GcsyncFrame.MAX_KELVIN,
            state.value.hue ?: 0,
            state.value.saturation ?: 100,
        )

    override suspend fun setEffect(effect: EffectType, brightness: Int, speed: Int) =
        setFxParams(
            effect,
            brightness,
            speed,
            state.value.kelvin ?: GcsyncFrame.MAX_KELVIN,
            state.value.hue ?: 0,
            state.value.saturation ?: 100,
        )

    /**
     * 按特效下发它自己那组参数（官方 App 每个 FX 只露几个旋钮）：
     * - M1..M12 白光组：亮度 + 色温（色温进 fx 帧的最后一个参数，[GcsyncFrame.cctStep] 档位）
     * - M21 HSI 循环：色相 + 饱和度进 B0 帧的两个字节，亮度单独发一帧
     * - M22 循环 / M24 心跳：亮度 + 速度
     * - M23 警车：亮度 + 配色类型（[POLICE_TYPES] 下标 0..7）
     *
     * @param second 通用第二参数：白光组忽略（用 [kelvin]），22/24 = 速度，23 = 类型
     */
    suspend fun setFxParams(
        effect: EffectType,
        brightness: Int,
        second: Int,
        kelvin: Int = GcsyncFrame.MAX_KELVIN,
        hue: Int = 0,
        saturation: Int = 100,
    ) {
        // 借用基类的 capability / 连接校验（这里显式调父类实现，避免走自己的单参 override）
        super.setEffect(effect)
        val index = effect.gcsyncIndex
            ?: throw UnsupportedOperationException("${device.name} 不支持非影器特效")
        if (effect.colorOnly && !device.supports(Capability.HSI)) {
            throw UnsupportedOperationException("${device.name} 是双色温/单色温灯，特效只支持到 M12")
        }
        if (index == 21) {
            send(
                GcsyncFrame.fxColor(
                    seq, address, group, index,
                    hue.coerceIn(0, 255), saturation.coerceIn(0, 100),
                ),
            )
            send(GcsyncFrame.brightness(seq, address, group, brightness.coerceIn(0, 100)))
        } else {
            val value = when (index) {
                in 1..12 -> GcsyncFrame.cctStep(kelvin)
                23 -> second.coerceIn(0, 7)
                else -> second.coerceIn(0, 100)
            }
            setFx(index, brightness, value)
        }
        updateState {
            it.copy(mode = LightMode.EFFECTS, effect = effect, hue = hue, saturation = saturation)
        }
    }

    suspend fun turbo() {
        send(GcsyncFrame.turbo(seq, address, group))
    }

    override suspend fun setFan(mode: FanMode) {
        super.setFan(mode)
        val level = when (mode) {
            FanMode.SMART -> GcsyncFrame.FAN_AUTO
            else -> GcsyncFrame.FAN_MANUAL
        }
        send(GcsyncFrame.fan(seq, address, group, level))
    }

    override suspend fun refresh() = Unit

    companion object {
        /** 每条命令占用广播的时长：官方实测 0.7~1.5 秒，这里取 1.2 秒。 */
        const val HOLD_MILLIS = 1_200L

        /** 广播间隔，单位 0.625ms：160 → 100ms，与官方 0x2036 参数 (0x00A0/0x00D2) 一致。 */
        const val ADV_INTERVAL_UNITS = 160

        /** 官方 App 在绑定帧里写死的地址来源示例，供默认值参考。 */
        val SAMPLE_ADDRESS = byteArrayOf(0x49, 0x70, 0x01)

        /** 手机是否具备 BLE 广播能力。 */
        fun isSupported(adapter: BluetoothAdapter?): Boolean =
            adapter != null && adapter.isEnabled && adapter.bluetoothLeAdvertiser != null
    }
}
