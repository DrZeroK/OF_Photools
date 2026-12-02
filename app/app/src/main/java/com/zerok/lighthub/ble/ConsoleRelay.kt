package com.zerok.lighthub.ble

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.data.DeviceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import android.net.Uri
import com.zerok.lighthub.ui.theme.AppearanceMode
import com.zerok.lighthub.ui.theme.GlassStyle
import com.zerok.lighthub.ui.theme.Wallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class ConsoleRelay(context: Context, private val repository: DeviceRepository, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val ble = BleClient(appContext)
    private var job: Job? = null
    private var saverJob: Job? = null
    /** Sends one frame of the given type to the console and returns its sequence byte; null while not connected. */
    private var send: (suspend (Int, ByteArray) -> Int)? = null
    /** Acks the console sends back: (sequence it answers, status). */
    private val acks = MutableSharedFlow<Pair<Int, Int>>(extraBufferCapacity = 8)
    private val _status = MutableStateFlow("连接小灯控台")
    val status = _status.asStateFlow()
    private val _screensaver = MutableStateFlow<String?>(null)
    /** Progress or result of the last screensaver transfer, for the settings page. */
    val screensaver = _screensaver.asStateFlow()

    fun toggle() {
        if (job?.isActive == true) {
            job?.cancel()
            return
        }
        job = scope.launch {
            _status.value = "正在搜索小灯控台"
            try {
                val device = ble.scanByName(listOf("LightHub Console"))
                val session = ble.connect(device, uuid(0), uuid(1), uuid(2))
                val connectedForRelay = mutableSetOf<LightDriver>()
                try {
                    // A larger ATT MTU carries a whole screensaver chunk in a few writes instead of ~30.
                    val step = maxOf(session.requestMtu(247), 23) - 5
                    coroutineScope {
                        var bytes = byteArrayOf()
                        var sequence = 0
                        val outgoing = Mutex()
                        suspend fun reply(type: Int, payload: ByteArray): Int = outgoing.withLock {
                            val frame = consoleFrame(type, ++sequence, payload)
                            for (offset in frame.indices step step) {
                                val part = frame.copyOfRange(offset, minOf(offset + step, frame.size))
                                session.writeNoResponse(byteArrayOf(offset.toByte(), (offset shr 8).toByte()) + part)
                            }
                            sequence and 0xff
                        }
                        val receiver = launch(start = CoroutineStart.UNDISPATCHED) {
                            var hello = false
                            var lamps = emptyList<LightDriver>()
                            session.notifications.collect { chunk ->
                                bytes += chunk
                                while (bytes.size >= 7) {
                                    if (bytes[0] != 76.toByte() || bytes[1] != 72.toByte() ||
                                        bytes[2] != 1.toByte() || bytes.le16(5) > 32
                                    ) {
                                        bytes = bytes.copyOfRange(1, bytes.size)
                                        continue
                                    }
                                    val length = bytes.le16(5)
                                    if (bytes.size < length + 9) break
                                    val frame = bytes.copyOfRange(0, length + 9)
                                    bytes = bytes.copyOfRange(length + 9, bytes.size)
                                    if (consoleCrc(frame, length + 7) != frame.le16(length + 7)) continue
                                    val payload = frame.copyOfRange(7, length + 7)
                                    when (frame[3].number()) {
                                        1 -> if (payload.size >= 2 && payload[0] == 1.toByte() &&
                                            payload[1].number() == payload.size - 2
                                        ) {
                                            hello = true
                                            reply(1, byteArrayOf(0, 5) + "Phone".encodeToByteArray())
                                            send = { type, payload -> reply(type, payload) }
                                        }
                                        6 -> if (payload.size == 2) acks.tryEmit(payload[0].number() to payload[1].number())
                                        2 -> if (hello && payload.isEmpty()) {
                                            lamps = repository.drivers.value.filter { it.device.supports(Capability.BRIGHTNESS) }
                                                .sortedByDescending { it.connectionState.value is ConnectionState.Connected }
                                                .take(12)
                                            reply(3, deviceList(lamps))
                                            lamps.forEachIndexed { index, driver -> reply(4, deviceState(index + 1, driver)) }
                                        }
                                        5 -> if (hello && payload.size == 12) {
                                            val handle = payload.le16(0)
                                            val driver = lamps.getOrNull(handle - 1)
                                            val result = if (driver == null || driver !in repository.drivers.value) 1
                                                else apply(driver, payload, connectedForRelay)
                                            reply(6, byteArrayOf(frame[4], result.toByte()))
                                            if (result == 0 && driver != null) reply(4, deviceState(handle, driver))
                                        }
                                    }
                                }
                            }
                        }
                        val disconnect = launch(start = CoroutineStart.UNDISPATCHED) {
                            session.disconnected.first()
                        }
                        session.enableNotifications()
                        _status.value = "灯控台已连接 · 点此断开"
                        disconnect.join()
                        receiver.cancel()
                    }
                } finally {
                    send = null
                    session.close()
                    withContext(NonCancellable) {
                        connectedForRelay.forEach { runCatching { it.disconnect() } }
                    }
                }
                _status.value = "灯控台已断开 · 点此重连"
            } catch (e: CancellationException) {
                _status.value = "连接小灯控台"
                throw e
            } catch (e: Exception) {
                _status.value = "灯控台连接失败 · 点此重试"
            }
        }
    }

    /**
     * Crops the picture at [uri] to the console screen, then sends it as its screensaver; null [uri] goes back
     * to the text screensaver. Runs in the app scope so leaving the settings page does not cut the transfer.
     */
    fun sendScreensaver(uri: Uri?) {
        if (saverJob?.isActive == true) return
        val send = send ?: run {
            _screensaver.value = "请先在「我的」连接小灯控台"
            return
        }
        saverJob = scope.launch {
            try {
                val jpeg = if (uri == null) {
                    withContext(Dispatchers.IO) { saverFile().delete() }
                    ByteArray(0)
                } else withContext(Dispatchers.Default) {
                    val photo = Wallpaper.decode(appContext, uri, longSide = 1200)
                    val cropped = Wallpaper.cropJpeg(photo, CONSOLE_WIDTH, CONSOLE_HEIGHT, SCREENSAVER_MAX)
                    saverFile().writeBytes(cropped)
                    veiled(cropped)
                }
                _screensaver.value = if (uri == null) "正在恢复文字屏保…" else "正在发送 0%"
                val result = sendScreensaverChunks(send, acks, jpeg) { percent -> _screensaver.value = "正在发送 $percent%" }
                _screensaver.value = when (result) {
                    0 -> if (uri == null) "已恢复文字屏保" else "屏保已更新"
                    null -> "灯控台没有响应，请确认固件已支持屏保图片"
                    3 -> "灯控台无法显示这张图片"
                    else -> "灯控台保存失败，请重试"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _screensaver.value = "无法读取这张图片"
            }
        }
    }

    /** Re-sends the stored screensaver with the current glass tint; called when the slider is released. */
    fun refreshScreensaver() {
        if (saverJob?.isActive == true) return
        val send = send ?: return
        saverJob = scope.launch {
            try {
                val source = withContext(Dispatchers.IO) { saverFile().takeIf { it.exists() }?.readBytes() }
                    ?: return@launch
                val jpeg = withContext(Dispatchers.Default) { veiled(source) }
                _screensaver.value = "正在按新的玻璃效果更新屏保…"
                val result = sendScreensaverChunks(send, acks, jpeg) { percent -> _screensaver.value = "正在发送 $percent%" }
                _screensaver.value = when (result) {
                    0 -> "屏保已更新"
                    null -> "灯控台没有响应，请确认固件已支持屏保图片"
                    3 -> "灯控台无法显示这张图片"
                    else -> "灯控台保存失败，请重试"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _screensaver.value = "无法更新屏保"
            }
        }
    }

    private fun saverFile() = File(appContext.filesDir, "console-saver.jpg")

    /** Applies the app's glass tint to the photo so the console screensaver follows the same setting. */
    private fun veiled(jpeg: ByteArray): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: error("unreadable screensaver")
        val veiled = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val alpha = (0.10f + 0.30f * GlassStyle.tint).coerceIn(0f, 1f)
        val veil = if (darkMode()) {
            android.graphics.Color.argb((alpha * 255).toInt(), 0, 0, 0)
        } else {
            android.graphics.Color.argb((alpha * 255).toInt(), 255, 255, 255)
        }
        Canvas(veiled).drawColor(veil)
        for (quality in intArrayOf(88, 78, 68, 58, 48)) {
            val bytes = ByteArrayOutputStream().also { veiled.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            if (bytes.size <= SCREENSAVER_MAX) return bytes
        }
        error("screensaver too large")
    }

    private fun darkMode(): Boolean {
        val mode = AppearanceMode.fromPreference(
            appContext.getSharedPreferences("appearance", Context.MODE_PRIVATE).getString("mode", null),
        )
        val systemDark = (appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return mode.isDark(systemDark)
    }

    private suspend fun apply(driver: LightDriver, data: ByteArray, connectedForRelay: MutableSet<LightDriver>): Int {
        val mask = data[2].number()
        val device = driver.device
        if (mask !in listOf(1, 2, 4, 24) || (mask == 1 && data[3].number() !in 0..1) ||
            (mask == 2 && data.le16(4) !in 0..1000) ||
            (mask == 4 && (!device.supports(Capability.CCT) || data.le16(6) !in device.minKelvin..device.maxKelvin)) ||
            (mask == 24 && (!device.supports(Capability.HSI) || data.le16(8) > 359 || data[10].number() > 100))
        ) return 3
        return try {
            if (driver.connectionState.value !is ConnectionState.Connected) {
                driver.connect()
                if (driver.connectionState.value is ConnectionState.Connected) connectedForRelay += driver
            }
            if (driver.connectionState.value !is ConnectionState.Connected) return 2
            when (mask) {
                1 -> driver.setPower(data[3] != 0.toByte())
                2 -> driver.setBrightness(data.le16(4))
                4 -> driver.setCct(data.le16(6))
                24 -> driver.setHsi(data.le16(8), data[10].number())
            }
            0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            4
        }
    }
}

/** Waveshare ESP32-S3-Touch-AMOLED-1.8 panel; the console centres any other size on black. */
internal const val CONSOLE_WIDTH = 368
internal const val CONSOLE_HEIGHT = 448
/** Matches the console's receive buffer (SAVER_MAX in firmware/console/main/saver.c). */
internal const val SCREENSAVER_MAX = 160 * 1024
/** Image bytes per 0x08 frame: the console's 512-byte frame payload minus the 8-byte header. */
internal const val SCREENSAVER_CHUNK = 504

/**
 * Sends [jpeg] as 0x08 Screensaver frames (total LE32 · offset LE32 · bytes), each answered by an Ack from the
 * console; an empty [jpeg] asks for the text screensaver back. A chunk without an answer is resent up to
 * three times. Returns 0 when the console has the whole image, its first non-zero Ack status, or null if
 * it stopped answering.
 */
internal suspend fun sendScreensaverChunks(
    send: suspend (Int, ByteArray) -> Int,
    acks: SharedFlow<Pair<Int, Int>>,
    jpeg: ByteArray,
    timeoutMillis: Long = 3_000,
    progress: (Int) -> Unit,
): Int? {
    var offset = 0
    do {
        val end = minOf(offset + SCREENSAVER_CHUNK, jpeg.size)
        val payload = ByteBuffer.allocate(8 + end - offset).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(jpeg.size).putInt(offset).put(jpeg, offset, end - offset).array()
        var status: Int? = null
        for (attempt in 1..3) {
            var sequence = -1
            // Subscribe before sending so a fast Ack cannot slip past.
            status = withTimeoutOrNull(timeoutMillis) {
                acks.onSubscription { sequence = send(8, payload) }.first { it.first == sequence }.second
            }
            if (status != null) break
        }
        if (status != 0) return status
        offset = end
        if (jpeg.isNotEmpty()) progress(offset * 100 / jpeg.size)
    } while (offset < jpeg.size)
    return 0
}

private fun uuid(number: Int) = UUID.fromString("484c420$number-a2a6-4b47-9120-a23a17b62137")
private fun Byte.number() = toInt() and 0xff
private fun ByteArray.le16(offset: Int) = this[offset].number() or (this[offset + 1].number() shl 8)
private fun ByteArrayOutputStream.le16(value: Int) {
    write(value and 0xff)
    write(value shr 8)
}

private fun deviceList(drivers: List<LightDriver>) = ByteArrayOutputStream().apply {
    write(drivers.size)
    drivers.forEachIndexed { index, driver ->
        val device = driver.device
        val prefix = when (device.brand) {
            Brand.GCSYNC -> "G "
            Brand.LTF -> "L "
            else -> ""
        }
        val ascii = device.name.filter { it in ' '..'~' }.trim()
        val name = (prefix + ascii.ifBlank { "${device.brand.name} ${index + 1}" })
            .take(26).encodeToByteArray()
        le16(index + 1)
        write(Capability.entries.filter(device::supports).sumOf { 1 shl it.ordinal })
        le16(device.minKelvin)
        le16(device.maxKelvin)
        write(name.size)
        write(name)
    }
}.toByteArray()

private fun deviceState(handle: Int, driver: LightDriver) = ByteArrayOutputStream().apply {
    val state = driver.state.value
    le16(handle)
    write(if (driver.connectionState.value is ConnectionState.Connected) 2 else 0)
    write(if (state.power == PowerState.UNKNOWN) 255 else state.power.ordinal)
    le16(state.brightness ?: 65535)
    le16(state.kelvin ?: 65535)
    le16(state.hue ?: 65535)
    write(state.saturation ?: 255)
    write(state.mode?.ordinal ?: 255)
    write(state.effect?.ordinal?.plus(1) ?: 0)
}.toByteArray()

internal fun consoleFrame(type: Int, sequence: Int, payload: ByteArray): ByteArray {
    val frame = byteArrayOf(76, 72, 1, type.toByte(), sequence.toByte(),
        payload.size.toByte(), (payload.size shr 8).toByte()) + payload
    val checksum = consoleCrc(frame, frame.size)
    return frame + byteArrayOf(checksum.toByte(), (checksum shr 8).toByte())
}

private fun consoleCrc(bytes: ByteArray, end: Int): Int {
    var crc = 0
    for (i in 2 until end) {
        crc = crc xor (bytes[i].number() shl 8)
        repeat(8) { crc = ((crc shl 1) xor (if (crc and 0x8000 != 0) 0x1021 else 0)) and 0xffff }
    }
    return crc
}
