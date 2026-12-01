package com.zerok.lighthub.driver.zhiyun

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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 智云 MOLUS G60 / X100（GATT FEE9，写 `…129600`，通知 `…129601`）。
 *
 * 智云是请求-响应式：每条控制帧带 16 位序号，设备用同序号 + `type=0x0001` 回包，
 * 1250 ms 内收不到就放弃这一条。连上后要做一轮握手：
 * `0x2003` 读型号 → `0x2005` 读控制地址 → 用该地址（X100 再补 0x8003）读亮度和色温，
 * 两个都读回来才算确认地址。没有地址不发任何控制帧。
 */
class ZhiyunDriver(context: Context, device: LightDevice) : BaseLightDriver(device) {
    private val ble = BleClient(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val exchangeLock = Mutex()

    private var session: GattSession? = null
    private var listeners: Job? = null
    private var pending: CompletableDeferred<ZhiyunFrame.Frame?>? = null
    private var pendingSequence = -1
    private var pendingCommand = -1
    private var sequence = 0
    private var remainder = ByteArray(0)

    private var target: Int? = null
    private var lastBrightness: Int? = null
    private var lastKelvin: Int? = null

    private val productCode: String? = ZhiyunProducts.productCode(device.name)

    var debugMac: String? = null

    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val remote = debugMac?.let { ble.device(it) }
                ?: ble.scanByName(ZhiyunFrame.PRODUCT_CODES.toList() + listOf("MOLUS", "ZHIYUN"), device.address.takeIf { it.isNotBlank() }, 30_000)
            val s = ble.connect(remote, SERVICE_UUID, WRITE_UUID, NOTIFY_UUID)
            s.enableNotifications()
            session = s
            remainder = ByteArray(0)
            listeners = scope.launch {
                launch { s.notifications.collect { onNotification(it) } }
                launch { s.disconnected.collect { onDisconnected() } }
            }
            handshake()
            setConnection(ConnectionState.Connected)
        } catch (e: Exception) {
            closeSession()
            setConnection(ConnectionState.Failed(e.message ?: "连接失败"))
        }
    }

    override fun close() = scope.cancel()

    override suspend fun disconnect() {
        closeSession()
        setConnection(ConnectionState.Disconnected)
    }

    private fun closeSession() {
        listeners?.cancel()
        listeners = null
        session?.close()
        session = null
        pending?.complete(null)
        pending = null
        target = null
        lastBrightness = null
        lastKelvin = null
    }

    private fun onDisconnected() {
        if (session != null) setConnection(ConnectionState.Disconnected)
    }

    /**
     * 握手：型号核对 → 读控制地址 → 用该地址试读亮度 + 色温；读不全就试 X100 的 0x8003。
     */
    private suspend fun handshake() {
        val info = ZhiyunFrame.readDeviceInfo(exchange(ZhiyunFrame.queryDeviceInfo(nextSequence()), ZhiyunFrame.CMD_DEVICE_INFO))
        if (info != null && productCode != null && info != productCode) {
            throw BleUnavailableException("识别到 $info，与工程记录的 $productCode 不一致，请重新绑定")
        }
        val reported = ZhiyunFrame.readDeviceId(
            exchange(ZhiyunFrame.queryDeviceId(nextSequence()), ZhiyunFrame.CMD_DEVICE_ID)
        )
        val candidates = linkedSetOf(reported ?: 0)
        if (productCode == "PL105") candidates += ZhiyunFrame.FALLBACK_TARGET_X100
        for (candidate in candidates) {
            val brightness = ZhiyunFrame.readBrightness(
                exchange(
                    ZhiyunFrame.query(nextSequence(), ZhiyunFrame.CMD_BRIGHTNESS, candidate),
                    ZhiyunFrame.CMD_BRIGHTNESS,
                ),
                candidate,
            ) ?: continue
            val kelvin = ZhiyunFrame.readTemperature(
                exchange(
                    ZhiyunFrame.query(nextSequence(), ZhiyunFrame.CMD_TEMPERATURE, candidate),
                    ZhiyunFrame.CMD_TEMPERATURE,
                ),
                candidate,
            ) ?: continue
            target = candidate
            lastBrightness = brightness.toInt()
            lastKelvin = kelvin
            updateState {
                it.copy(
                    power = if (brightness > 0) PowerState.ON else PowerState.OFF,
                    brightness = (brightness * 10).toInt(),
                    kelvin = kelvin,
                    mode = LightMode.CCT,
                )
            }
            return
        }
        throw BleUnavailableException("没收到智云灯具的亮度/色温回读，请确认灯已配网并关掉占用蓝牙的应用")
    }

    private fun nextSequence(): Int {
        sequence = (sequence + 1) and 0xFFFF
        return sequence
    }

    /** 发一帧并等同序号回复，超时 1250 ms 返回 null（参考实现的 zhiyunReplyTimeout）。 */
    private suspend fun exchange(bytes: ByteArray, command: Int): ZhiyunFrame.Frame? = exchangeLock.withLock {
        val s = session ?: throw BleUnavailableException("未连接")
        val deferred = CompletableDeferred<ZhiyunFrame.Frame?>()
        pending = deferred
        pendingSequence = ZhiyunFrame.le16(bytes, 6)
        pendingCommand = command
        try {
            s.writeNoResponse(bytes)
            delay(INTERVAL_MS)
            withTimeoutOrNull(REPLY_TIMEOUT_MS) { deferred.await() }
        } finally {
            if (pending === deferred) pending = null
        }
    }

    private fun onNotification(bytes: ByteArray) {
        val (rest, frames) = ZhiyunFrame.parse(remainder, bytes)
        remainder = rest
        val deferred = pending ?: return
        val reply = frames.firstOrNull {
            it.type == ZhiyunFrame.TYPE_REPLY && it.sequence == pendingSequence && it.command == pendingCommand
        } ?: return
        pending = null
        deferred.complete(reply)
    }

    private suspend fun sendControl(frame: ByteArray, command: Int) {
        // 控制帧不强制等回复：设备可能不回，超时只是让我们继续。
        exchange(frame, command)
    }

    private fun settings(on: Boolean, brightness: Int, kelvin: Int): Pair<Int, Int> {
        val percent = ZhiyunFrame.normalizeBrightness(if (on) (brightness + 5) / 10 else 0)
        return percent to ZhiyunFrame.normalizeKelvin(kelvin)
    }

    /** 参考实现：亮度 > 0 且色温变了 → 先发色温；亮度变了 → 再发亮度。 */
    private suspend fun apply(on: Boolean, brightness: Int, kelvin: Int, force: Boolean = false) {
        val address = target ?: throw BleUnavailableException("智云控制地址尚未确认，请重新连接")
        val (percent, k) = settings(on, brightness, kelvin)
        if (percent > 0 && (force || lastKelvin != k)) {
            sendControl(ZhiyunFrame.temperature(nextSequence(), address, k), ZhiyunFrame.CMD_TEMPERATURE)
            lastKelvin = k
        }
        if (force || lastBrightness != percent) {
            sendControl(ZhiyunFrame.brightness(nextSequence(), address, percent.toDouble()), ZhiyunFrame.CMD_BRIGHTNESS)
            lastBrightness = percent
        }
        updateState {
            it.copy(
                power = if (percent > 0) PowerState.ON else PowerState.OFF,
                brightness = percent * 10,
                kelvin = k,
                mode = LightMode.CCT,
            )
        }
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        apply(on, state.value.brightness ?: 1000, state.value.kelvin ?: 5600, force = true)
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        apply(true, value, state.value.kelvin ?: 5600)
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        apply(true, state.value.brightness ?: 1000, kelvin, force = true)
    }

    override suspend fun refresh() {
        val address = target ?: return
        ZhiyunFrame.readBrightness(
            exchange(
                ZhiyunFrame.query(nextSequence(), ZhiyunFrame.CMD_BRIGHTNESS, address),
                ZhiyunFrame.CMD_BRIGHTNESS,
            ),
            address,
        )?.let { brightness ->
            lastBrightness = brightness.toInt()
            updateState { it.copy(brightness = (brightness * 10).toInt()) }
        }
        ZhiyunFrame.readTemperature(
            exchange(
                ZhiyunFrame.query(nextSequence(), ZhiyunFrame.CMD_TEMPERATURE, address),
                ZhiyunFrame.CMD_TEMPERATURE,
            ),
            address,
        )?.let { kelvin ->
            lastKelvin = kelvin
            updateState { it.copy(kelvin = kelvin) }
        }
    }

    private companion object {
        const val INTERVAL_MS = 60L
        const val REPLY_TIMEOUT_MS = 1_250L
        val SERVICE_UUID: java.util.UUID = java.util.UUID.fromString("0000fee9-0000-1000-8000-00805f9b34fb")
        val WRITE_UUID: java.util.UUID = java.util.UUID.fromString("d44bc439-abfd-45a2-b575-925416129600")
        val NOTIFY_UUID: java.util.UUID = java.util.UUID.fromString("d44bc439-abfd-45a2-b575-925416129601")
    }
}

/** 扫描名到产品码：`PL103`/`PL105`，或 `MOLUS G60` / `MOLUS X100`。 */
object ZhiyunProducts {
    fun productCode(name: String?): String? {
        val text = name?.trim()?.uppercase() ?: return null
        if (text.isBlank()) return null
        ZhiyunFrame.PRODUCT_CODES.firstOrNull { text.startsWith(it) }?.let { return it }
        val model = text.removePrefix("ZHIYUN").trim().removePrefix("MOLUS").trim()
        return when {
            model.startsWith("G60") -> "PL103"
            model.startsWith("X100") -> "PL105"
            else -> null
        }
    }
}
