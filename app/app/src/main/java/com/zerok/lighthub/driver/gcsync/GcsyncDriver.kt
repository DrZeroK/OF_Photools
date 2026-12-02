package com.zerok.lighthub.driver.gcsync

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.SystemClock
import android.util.Log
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private var pendingStop: CancellableContinuation<Unit>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var idleStop: Job? = null

    /** 同一时刻只允许一条帧在换广播数据，否则「等上一帧播完」的节奏会被并发打乱。 */
    private val sendLock = Mutex()

    /** 帧节奏：不同命令之间要留出上空口的时间（见 [FramePacer]）。 */
    private val pacer = FramePacer(FRAME_AIR_MILLIS)

    /** 最近一次 startAdvertisingSet 的系统状态码，失败时用来区分「被占用」还是「不支持」。 */
    @Volatile
    private var lastStartStatus = AdvertisingSetCallback.ADVERTISE_SUCCESS

    /** 最近一帧的十六进制文本，配对页用来核对自己到底发出了什么。 */
    @Volatile
    var lastFrameHex: String? = null
        private set

    private val setCallback = object : AdvertisingSetCallback() {
        override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
            if (status == ADVERTISE_SUCCESS) advSet = set
            lastStartStatus = status
            Log.i(TAG, "adv set started status=$status txPower=$txPower")
            pendingStart?.takeIf { it.isActive }?.resume(status == ADVERTISE_SUCCESS)
        }

        override fun onAdvertisingSetStopped(set: AdvertisingSet?) {
            advSet = null
            Log.i(TAG, "adv set stopped")
            pendingStop?.takeIf { it.isActive }?.resume(Unit)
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

    // 仓库里的驱动会反复 connect/disconnect：只停广播、不取消 scope，否则重连后自动停广播的计时永远不会触发。
    override suspend fun disconnect() = stop()

    /** 一次性驱动（配对页的探针）用完调用，之后不可再用。 */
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
            .addManufacturerData(GcsyncFrame.MANUFACTURER_ID, frame)
            .build()

    /**
     * 下发一帧：启动广播集（或热更新），由控制器按 100ms 间隔重复播发，
     * 空闲 [hold] 毫秒后自动停掉广播集 —— 与官方 App 一致（每条命令只占用 1 秒左右，不长期占用）。
     *
     * 换到另一条命令前先等上一帧播够 [FRAME_AIR_MILLIS]：只热更新、不等待的话，
     * 连着发的第 2、3 条命令根本没机会上空口（快捷操作里「亮度不生效」就是这么来的）。
     *
     * @param advance 是否推进 seq；重复广播同一帧（如绑定）时传 false。
     */
    @SuppressLint("MissingPermission")
    private suspend fun send(frame: ByteArray, advance: Boolean = true, hold: Long = HOLD_MILLIS) {
        sendLock.withLock { deliver(frame, advance, hold) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun deliver(frame: ByteArray, advance: Boolean, hold: Long) {
        val adv = advertiser ?: throw BleUnavailableException("未连接")
        val wait = pacer.gapBefore(frame, SystemClock.elapsedRealtime())
        if (wait > 0) delay(wait)
        lastFrameHex = frame.joinToString(" ") { "%02X".format(it) }
        Log.i(TAG, "send seq=$seq hold=$hold ${lastFrameHex}")
        val data = advertiseData(frame)
        val live = advSet
        if (live != null) {
            try {
                live.setAdvertisingData(data)
                Log.i(TAG, "  → 复用现有广播集热更新")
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
            if (!startAdvertising(adv, params, data)) {
                Log.w(TAG, "startAdvertisingSet 失败 status=$lastStartStatus")
                throw BleUnavailableException(
                    when (lastStartStatus) {
                        AdvertisingSetCallback.ADVERTISE_FAILED_ALREADY_STARTED ->
                            "广播集已被占用（status=3），另一台灯的广播还没停，请再点一次"
                        AdvertisingSetCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS ->
                            "系统广播集数量已满（status=1）"
                        AdvertisingSetCallback.ADVERTISE_FAILED_DATA_TOO_LARGE ->
                            "广播数据超长（status=2）"
                        AdvertisingSetCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED ->
                            "本机不支持 BLE 广播（status=5）"
                        else -> "广播启动失败 status=$lastStartStatus"
                    },
                )
            }
        }
        if (advance) seq = if (seq >= 0xFF) 1 else seq + 1
        if (hold > 0) {
            armIdleStop(hold)
        } else {
            // 常开广播（绑定帧）：上一条命令留下的「到点自动停」必须取消，
            // 否则配对广播会在几秒后自己断掉。
            idleStop?.cancel()
            idleStop = null
        }
    }

    /**
     * 启动广播集，遇到「广播集被占用」时重试。
     *
     * 一加 12 实测（2026-12-01）：`AdvertisingSet` 允许两台影器同时各跑一个 legacy 广播集，
     * 一个快捷操作里连发两台都在 status=0 起来了。但控制器能开的广播集数量因机型而异，
     * 而且 `stopAdvertisingSet` 是异步的 —— 上一次的集合还没停干净时就会回
     * `ADVERTISE_FAILED_ALREADY_STARTED`，那一帧等于没发。所以这里等一下再试，
     * 最多 [START_ATTEMPTS] × [START_RETRY_MILLIS]，约 2 秒。
     */
    @SuppressLint("MissingPermission")
    private suspend fun startAdvertising(
        adv: BluetoothLeAdvertiser,
        params: AdvertisingSetParameters,
        data: AdvertiseData,
    ): Boolean {
        repeat(START_ATTEMPTS) { attempt ->
            val ok = withTimeoutOrNull(START_TIMEOUT_MILLIS) {
                suspendCancellableCoroutine { cont ->
                    pendingStart = cont
                    adv.startAdvertisingSet(params, data, null, null, null, setCallback)
                }
            } ?: false
            if (ok) return true
            if (lastStartStatus != AdvertisingSetCallback.ADVERTISE_FAILED_ALREADY_STARTED) return false
            if (attempt == START_ATTEMPTS - 1) return false
            Log.i(TAG, "广播集被占用，${START_RETRY_MILLIS}ms 后重试（第 ${attempt + 1} 次）")
            delay(START_RETRY_MILLIS)
        }
        return false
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
        // 广播停掉后上一帧已经不在空中了，节奏从头算。
        pacer.reset()
    }

    /**
     * 停广播并等系统回调。
     *
     * `stopAdvertisingSet` 是异步的：上一条广播（典型是配对帧）还没停干净就
     * `startAdvertisingSet` 新集合，系统会直接回 `ADVERTISE_FAILED_ALREADY_STARTED`，
     * 这一帧就彻底发不出去。所以「停一条 → 立刻发下一帧」必须先等回调。
     */
    @SuppressLint("MissingPermission")
    private suspend fun stopAdvertisingAndWait(timeoutMillis: Long = STOP_TIMEOUT_MILLIS) {
        if (advSet == null) return
        withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine<Unit> { cont ->
                pendingStop = cont
                runCatching { advertiser?.stopAdvertisingSet(setCallback) }
            }
        }
        pendingStop = null
        advSet = null
        pacer.reset()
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
     * 停止绑定广播并等它真正停掉，之后才允许下发下一条命令。
     * 配对页「先配对、再测试开/关灯」就是靠这个顺序，否则测试帧的广播集会起不来。
     */
    suspend fun bindStopAndWait() {
        idleStop?.cancel()
        idleStop = null
        stopAdvertisingAndWait()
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

    override suspend fun setPower(on: Boolean) = setPower(on, HOLD_MILLIS)

    /**
     * 单发一次开关帧。
     *
     * @param holdMillis 这一帧占用广播的时长。配对页的一次性测试用更长的窗口
     *   （见 [TEST_HOLD_MILLIS]），一次点击就发一帧，窗口太短会被灯漏掉。
     */
    suspend fun setPower(on: Boolean, holdMillis: Long) {
        super.setPower(on)
        send(
            if (on) GcsyncFrame.on(seq, address, group) else GcsyncFrame.off(seq, address, group),
            hold = holdMillis,
        )
        // 开关帧是白光模式（params[1]=01）：开灯后灯回到常亮白光，所以页面状态也跟着回色温页。
        updateState {
            if (on) {
                it.copy(power = PowerState.ON, mode = LightMode.CCT, effect = null)
            } else {
                it.copy(power = PowerState.OFF)
            }
        }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        val percent = (value / 10).coerceIn(0, 100)
        send(GcsyncFrame.brightness(seq, address, group, percent))
        updateState { it.copy(brightness = value) }
    }

    /**
     * 场景 / 快捷操作下发：**一帧到底**。
     *
     * 影器是逐条命令的单向广播：翻页式的「先 setBrightness 再 setCct」会连换两次广播数据，
     * 前一帧（亮度）往往一次都没上空口 —— 表现就是「改得了色温，亮度完全不动」。
     * 官方 App 的「常亮」本身就是白光组 M1 帧 `A0 00 03 01 BRI CCT`，亮度 + 色温在一帧里，
     * 所以这里也只发这一帧（或特效帧），**不再先补一帧 `41` 开灯**：
     *
     * `41` 帧的 params 是 `00 01 01 00 00`，不带亮度，灯会先按自己记住的亮度点亮
     * （记忆值为 0 时被硬件夹到最低档 4%），隔 [FRAME_AIR_MILLIS] 才收到目标亮度的 M1 帧 ——
     * 灯在 0% 时点快捷操作就会看到「先 4% 再跳到目标值」。灯本来就没灭时 `41` 是空操作，
     * 所以这个问题只在亮度为 0 时暴露。
     *
     * 一起发出去的 M1 / 特效帧本身就带着「常亮 + 目标亮度」的意思，灯收到即输出，
     * 和官方 App 点 FX 图标每次只发一帧（seq 每次只 +1）的抓包一致。
     */
    override suspend fun applySettings(power: Boolean, brightness: Int?, kelvin: Int?, effect: EffectType?) {
        if (!power) {
            setPower(false)
            return
        }
        val percent = ((brightness ?: state.value.brightness ?: 1_000) / 10).coerceIn(0, 100)
        val white = kelvin ?: state.value.kelvin ?: device.minKelvin
        when {
            // 特效帧自带亮度和速度（官方 FX 页的旋钮），不需要再单发 0x43 / 0x46
            effect != null && device.supports(Capability.EFFECTS) -> {
                setFxParams(
                    effect, percent, 100, white,
                    state.value.hue ?: 0, state.value.saturation ?: 100,
                )
                updateState { it.copy(power = PowerState.ON, brightness = brightness ?: it.brightness) }
            }

            device.supports(Capability.EFFECTS) -> {
                send(GcsyncFrame.fx(seq, address, group, 1, percent, GcsyncFrame.cctStep(white)))
                updateState {
                    it.copy(
                        power = PowerState.ON,
                        mode = LightMode.CCT,
                        effect = null,
                        brightness = brightness ?: it.brightness,
                        kelvin = white,
                    )
                }
            }

            // 理论上不会走到：影器各型号都有白光组特效。留个只发参数的后备路径。
            else -> {
                setPower(true)
                brightness?.let { setBrightness(it) }
                if (device.supports(Capability.CCT)) setCct(white, 100)
            }
        }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        send(GcsyncFrame.cct(seq, address, group, kelvin))
        updateState { it.copy(kelvin = kelvin, mode = LightMode.CCT, effect = null) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        send(GcsyncFrame.hsi(seq, address, group, hue, saturation, brightnessPercent()))
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI, effect = null) }
    }

    /** 统一状态 0..1000 → 影器帧里的 0..100 百分比。 */
    private fun brightnessPercent(): Int = ((state.value.brightness ?: 1_000) / 10).coerceIn(0, 100)

    /**
     * 切到某个控制页对应的光输出。
     *
     * 影器的帧里没有「当前页面」这一项，界面切页必须真发一帧：
     * 官方 App 的「常亮」就是白光组 M1（`A0` 帧，一次带亮度 + 色温档位），
     * 所以从特效切回色温页要发 M1，灯才会退出特效回到常亮；
     * 单独发 `46`（色温）或 `43`（亮度）只是改参数，灯照旧跑特效。
     */
    override suspend fun setMode(mode: LightMode) {
        requireConnected()
        val percent = brightnessPercent()
        when (mode) {
            LightMode.CCT -> {
                // 还没调过色温时按色温页滑杆的显示值（下限）发，避免切页瞬间色温跳到别处。
                val kelvin = state.value.kelvin ?: device.minKelvin
                when {
                    device.supports(Capability.EFFECTS) ->
                        send(GcsyncFrame.fx(seq, address, group, 1, percent, GcsyncFrame.cctStep(kelvin)))
                    device.supports(Capability.CCT) ->
                        send(GcsyncFrame.cct(seq, address, group, kelvin))
                    else -> send(GcsyncFrame.brightness(seq, address, group, percent))
                }
                updateState { it.copy(mode = LightMode.CCT, effect = null, kelvin = kelvin) }
            }
            LightMode.HSI -> {
                if (device.supports(Capability.HSI)) {
                    send(
                        GcsyncFrame.hsi(
                            seq, address, group,
                            state.value.hue ?: 0, state.value.saturation ?: 100, percent,
                        ),
                    )
                }
                updateState { it.copy(mode = LightMode.HSI, effect = null) }
            }
            LightMode.EFFECTS -> {
                val effect = state.value.effect
                if (effect != null) {
                    setFxParams(
                        effect,
                        percent,
                        100,
                        state.value.kelvin ?: GcsyncFrame.MAX_KELVIN,
                        state.value.hue ?: 0,
                        state.value.saturation ?: 100,
                    )
                } else {
                    updateState { it.copy(mode = LightMode.EFFECTS) }
                }
            }
        }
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
        // 影器型号表没有 Capability.FAN（官方 App 的风扇页只有自动 / 手动两档），
        // 不走基类的 capability 校验，只要求已连接。
        requireConnected()
        val auto = mode == FanMode.SMART
        send(GcsyncFrame.fan(seq, address, group, if (auto) GcsyncFrame.FAN_AUTO else GcsyncFrame.FAN_MANUAL))
        updateState { it.copy(fanMode = if (auto) FanMode.SMART else FanMode.MANUAL) }
    }

    override suspend fun refresh() = Unit

    companion object {
        private const val TAG = "GcsyncDriver"

        /** 每条命令占用广播的时长：官方实测 0.7~1.5 秒，这里取 1.2 秒。 */
        const val HOLD_MILLIS = 1_200L

        /**
         * 配对页「测试开 / 关灯」一次的广播时长。
         * 官方 App 的开关帧在空中约 5 秒；一次性点击只有这一帧，窗口给足才不会漏。
         */
        const val TEST_HOLD_MILLIS = 2_500L

        /** 等 `stopAdvertisingSet` 回调的上限，超时也继续往下走（不阻塞用户操作）。 */
        const val STOP_TIMEOUT_MILLIS = 800L

        /**
         * 一条帧至少要在空中待这么久，才允许被「另一条命令」顶掉。
         *
         * 广播间隔 100~131ms，600ms ≈ 重复 5 次，和官方 App 每条命令占用 0.7~1.5 秒的数量级一致；
         * 太短灯会漏帧（快捷操作里亮度没反应），太长则点一下要等半天。
         */
        const val FRAME_AIR_MILLIS = 600L

        /** 等 `startAdvertisingSet` 回调的上限。 */
        const val START_TIMEOUT_MILLIS = 3_000L

        /** 广播集被别的灯占着时的重试次数与间隔：约 2 秒，够对方 [HOLD_MILLIS] 到点收工。 */
        const val START_ATTEMPTS = 6
        const val START_RETRY_MILLIS = 350L

        /** 广播间隔，单位 0.625ms：160 → 100ms，与官方 0x2036 参数 (0x00A0/0x00D2) 一致。 */
        const val ADV_INTERVAL_UNITS = 160

        /** 官方 App 在绑定帧里写死的地址来源示例，供默认值参考。 */
        val SAMPLE_ADDRESS = byteArrayOf(0x49, 0x70, 0x01)

        /** 手机是否具备 BLE 广播能力。 */
        fun isSupported(adapter: BluetoothAdapter?): Boolean =
            adapter != null && adapter.isEnabled && adapter.bluetoothLeAdvertiser != null
    }
}
