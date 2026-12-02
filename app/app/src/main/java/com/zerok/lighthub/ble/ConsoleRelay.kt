package com.zerok.lighthub.ble

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.core.model.currentLydModel
import com.zerok.lighthub.data.DeviceRepository
import com.zerok.lighthub.driver.nanlink.NanlinkProtocol
import com.zerok.lighthub.mesh.nordic.NordicMeshStack
import com.zerok.lighthub.ui.theme.AppearanceMode
import com.zerok.lighthub.ui.theme.GlassStyle
import com.zerok.lighthub.ui.theme.Wallpaper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
import java.util.Calendar
import java.util.UUID
import java.util.zip.CRC32

class ConsoleRelay(context: Context, private val repository: DeviceRepository, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val ble = BleClient(appContext)
    private val prefs = appContext.getSharedPreferences("console_relay", Context.MODE_PRIVATE)
    private val meshStack by lazy { NordicMeshStack.get(appContext) }
    private var job: Job? = null
    private var saverJob: Job? = null
    private var soundJob: Job? = null
    private var lamps: List<LightDriver> = emptyList()
    /** Sends one frame of the given type to the console and returns its sequence byte; null while not connected. */
    private var send: (suspend (Int, ByteArray) -> Int)? = null
    /** Acks the console sends back: (sequence it answers, status). */
    private val acks = MutableSharedFlow<Pair<Int, Int>>(extraBufferCapacity = 8)
    private val _status = MutableStateFlow("连接小灯控台")
    val status = _status.asStateFlow()
    private val _screensaver = MutableStateFlow<String?>(null)
    /** Progress or result of the last screensaver transfer, for the settings page. */
    val screensaver = _screensaver.asStateFlow()
    private val _sound = MutableStateFlow<String?>(null)
    /** Progress or result of the last BOOT sound transfer, for the settings page. */
    val sound = _sound.asStateFlow()

    /** Devices ticked in 灯控台显示的设备; all of them when the user never chose. */
    fun visibleDeviceIds(): Set<String> =
        prefs.getStringSet("devices", null) ?: repository.drivers.value.map { it.device.id }.toSet()

    fun setVisibleDevices(ids: Set<String>) {
        prefs.edit().putStringSet("devices", ids).apply()
        refresh()
    }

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
                    // A larger ATT MTU carries a whole blob chunk in a few writes instead of ~30.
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
                            session.notifications.collect { chunk ->
                                bytes += chunk
                                while (bytes.size >= 7) {
                                    if (bytes[0] != 76.toByte() || bytes[1] != 72.toByte() ||
                                        bytes[2] != 1.toByte() || bytes.le16(5) > RELAY_PAYLOAD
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
                                            send = { type, data -> reply(type, data) }
                                            reply(0x0d, clockPayload())
                                        }
                                        6 -> if (payload.size == 2) acks.tryEmit(payload[0].number() to payload[1].number())
                                        2 -> if (hello && payload.isEmpty()) {
                                            lamps = selectedLamps()
                                            reply(3, deviceList(lamps))
                                            lamps.forEachIndexed { index, driver -> reply(4, deviceState(index + 1, driver)) }
                                        }
                                        8 -> if (hello && payload.isEmpty()) {
                                            launch { runCatching { sendSync { type, data -> reply(type, data) } } }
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
                    lamps = emptyList()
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

    /** Re-sends the list after the user changes 灯控台显示的设备 while connected. */
    fun refresh() {
        val sendNow = send ?: return
        scope.launch {
            lamps = selectedLamps()
            runCatching {
                sendNow(3, deviceList(lamps))
                lamps.forEachIndexed { index, driver -> sendNow(4, deviceState(index + 1, driver)) }
            }
        }
    }

    fun syncClock() {
        val sendNow = send ?: return
        scope.launch { runCatching { sendNow(0x0d, clockPayload()) } }
    }

    /**
     * Crops the picture at [uri] to the console screen and sends it as its screensaver. Runs in the app
     * scope so leaving the settings page does not cut the transfer.
     */
    fun sendScreensaver(uri: Uri) {
        if (saverJob?.isActive == true) return
        saverJob = scope.launch {
            try {
                if (send == null && !ensureConnected()) {
                    _screensaver.value = "未找到小灯控台，请先开机并在「我的」重试"
                    return@launch
                }
                val sendNow = send ?: return@launch
                val jpeg = withContext(Dispatchers.Default) {
                    val photo = Wallpaper.decode(appContext, uri, longSide = 1200)
                    val cropped = Wallpaper.cropJpeg(photo, CONSOLE_WIDTH, CONSOLE_HEIGHT, SCREENSAVER_MAX)
                    saverFile().writeBytes(cropped)
                    veiled(cropped)
                }
                _screensaver.value = "正在发送 0%"
                val result = sendBlobChunks(sendNow, acks, 0x0a, 0x0b, 0x0c, jpeg) { percent ->
                    _screensaver.value = "正在发送 $percent%"
                }
                _screensaver.value = when (result) {
                    0 -> "屏保已更新"
                    null -> "灯控台没有响应，请确认固件已支持屏保图片"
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
        val sendNow = send ?: return
        saverJob = scope.launch {
            try {
                val source = withContext(Dispatchers.IO) { saverFile().takeIf { it.exists() }?.readBytes() }
                    ?: return@launch
                val jpeg = withContext(Dispatchers.Default) { veiled(source) }
                _screensaver.value = "正在按新的玻璃效果更新屏保…"
                val result = sendBlobChunks(sendNow, acks, 0x0a, 0x0b, 0x0c, jpeg) { percent ->
                    _screensaver.value = "正在发送 $percent%"
                }
                _screensaver.value = when (result) {
                    0 -> "屏保已更新"
                    null -> "灯控台没有响应，请确认固件已支持屏保图片"
                    else -> "灯控台保存失败，请重试"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _screensaver.value = "无法更新屏保"
            }
        }
    }

    /** Converts the picked audio to 16 kHz mono s16le PCM and sends it as the console's BOOT sound. */
    fun sendSound(uri: Uri) {
        if (soundJob?.isActive == true) return
        soundJob = scope.launch {
            try {
                if (send == null && !ensureConnected()) {
                    _sound.value = "未找到小灯控台，请先开机并在「我的」重试"
                    return@launch
                }
                val sendNow = send ?: return@launch
                _sound.value = "正在准备音效…"
                val pcm = pcm16kMono(appContext, uri, SOUND_MAX)
                _sound.value = "正在发送 0%"
                val result = sendBlobChunks(sendNow, acks, 0x0e, 0x0f, 0x10, pcm) { percent ->
                    _sound.value = "正在发送 $percent%"
                }
                _sound.value = when (result) {
                    0 -> "开机音效已更新"
                    null -> "灯控台没有响应，请重试"
                    else -> "灯控台保存失败，请换一个更短的音效"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _sound.value = e.message ?: "无法读取这个音频"
            }
        }
    }

    /** Starts the relay when needed and waits for the Hello handshake, so transfer buttons work on their own. */
    private suspend fun ensureConnected(): Boolean {
        if (send != null) return true
        if (job?.isActive != true) toggle()
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            if (send != null) return true
            if (job?.isActive != true) return send != null
            delay(200)
        }
        return send != null
    }

    private fun selectedLamps(): List<LightDriver> {
        val ids = visibleDeviceIds()
        return repository.drivers.value
            .filter { it.device.id in ids && it.device.supports(Capability.BRIGHTNESS) }
            .sortedByDescending { it.connectionState.value is ConnectionState.Connected }
            .take(12)
    }

    private fun visibleDevices(): List<LightDevice> {
        val ids = visibleDeviceIds()
        return repository.drivers.value.map { it.device }.filter { it.id in ids }.take(12)
    }

    private suspend fun sendSync(reply: suspend (Int, ByteArray) -> Int) {
        val devices = visibleDevices()
        if (devices.isEmpty()) {
            reply(9, byteArrayOf(0, 0))
            return
        }
        devices.forEachIndexed { index, device -> reply(9, syncRecord(index, devices.size, device)) }
    }

    private suspend fun syncRecord(index: Int, total: Int, device: LightDevice): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(index)
        out.write(total)
        out.write(consoleText(device.brand.name))
        out.write(Capability.entries.filter(device::supports).sumOf { 1 shl it.ordinal })
        out.le16(device.minKelvin)
        out.le16(device.maxKelvin)
        out.write(consoleText(device.address))
        out.write(device.lydAddress?.channel ?: 0)
        out.write(device.lydAddress?.group?.minus('A') ?: 0)
        out.write(consoleText(device.name))
        out.write(consoleText(modelLabel(device)))
        meshBlock(device)?.let { out.write(it) }
        return out.toByteArray()
    }

    /** 43-byte block that lets the console send vendor frames for a light in our own SIG Mesh network. */
    private suspend fun meshBlock(device: LightDevice): ByteArray? {
        if (device.brand !in MESH_BRANDS) return null
        val unicast = device.meshAddress ?: return null
        val credentials = runCatching { meshStack.syncCredentials(unicast) }.getOrNull() ?: return null
        val nanlink = if (device.brand == Brand.NANLINK) {
            runCatching { NanlinkProtocol.fromUuid(credentials.uuid) }.getOrNull()
        } else {
            null
        }
        return meshBlock(credentials, nanlink)
    }

    private fun clockPayload(): ByteArray {
        val now = Calendar.getInstance()
        return ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(now.get(Calendar.YEAR).toShort())
            .put((now.get(Calendar.MONTH) + 1).toByte())
            .put(now.get(Calendar.DAY_OF_MONTH).toByte())
            .put(now.get(Calendar.HOUR_OF_DAY).toByte())
            .put(now.get(Calendar.MINUTE).toByte())
            .put(now.get(Calendar.SECOND).toByte())
            .array()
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
/** Picture payload limit of the console's saver partition. */
internal const val SCREENSAVER_MAX = 512 * 1024
/** BOOT sound limit of the console's sound partition (16 kHz mono s16le PCM). */
internal const val SOUND_MAX = 256 * 1024
/** Blob bytes per frame: the console's 640-byte payload minus the 4-byte offset. */
internal const val BLOB_CHUNK = 480
/** The console's receive buffer for one relay payload. */
internal const val RELAY_PAYLOAD = 640

private val MESH_BRANDS = setOf(
    Brand.NANLINK, Brand.GODOX, Brand.AMARAN, Brand.LUMIN, Brand.JINBEI, Brand.VILTROX,
)

/** Length-prefixed UTF-8, cut at a character boundary and capped at [max] bytes. */
internal fun consoleText(value: String, max: Int = 38): ByteArray {
    val bytes = value.toByteArray(Charsets.UTF_8)
    var n = minOf(bytes.size, max)
    if (n < bytes.size) {
        while (n > 0 && (bytes[n].toInt() and 0xc0) == 0x80) n--
    }
    return byteArrayOf(n.toByte()) + bytes.copyOf(n)
}

/**
 * SyncDevice mesh block (43 bytes): element · AppKey · NetKey · IV index (u32) · console unicast ·
 * NANLINK channel · NANLINK flags (bit 0 light type, bit 1 wand). Integers little-endian.
 */
internal fun meshBlock(credentials: NordicMeshStack.SyncCredentials, nanlink: NanlinkProtocol?) =
    ByteBuffer.allocate(43).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(credentials.element.toShort())
        .put(credentials.appKey)
        .put(credentials.netKey)
        .putInt(credentials.ivIndex.toInt())
        .putShort(NordicMeshStack.CONSOLE_UNICAST.toShort())
        .putShort((nanlink?.channel ?: 0).toShort())
        .put(((nanlink?.lightType ?: 0) and 1 or if (nanlink?.wandCctMode == true) 2 else 0).toByte())
        .array()

/**
 * Sends [data] as Begin · Chunk… · End frames. The console acks every frame (0 success, 4 failure);
 * a frame without an answer is resent up to three times. Returns 0, the first non-zero status, or null.
 */
internal suspend fun sendBlobChunks(
    send: suspend (Int, ByteArray) -> Int,
    acks: SharedFlow<Pair<Int, Int>>,
    beginType: Int,
    chunkType: Int,
    endType: Int,
    data: ByteArray,
    timeoutMillis: Long = 3_000,
    progress: (Int) -> Unit,
): Int? {
    suspend fun exchange(type: Int, payload: ByteArray): Int? {
        var status: Int? = null
        for (attempt in 1..3) {
            var sequence = -1
            // Subscribe before sending so a fast Ack cannot slip past.
            status = withTimeoutOrNull(timeoutMillis) {
                acks.onSubscription { sequence = send(type, payload) }.first { it.first == sequence }.second
            }
            if (status != null) break
        }
        return status
    }

    exchange(beginType, le32(data.size))?.let { if (it != 0) return it } ?: return null
    var offset = 0
    while (offset < data.size) {
        val end = minOf(offset + BLOB_CHUNK, data.size)
        val payload = ByteBuffer.allocate(4 + end - offset).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(offset)
            .put(data, offset, end - offset)
            .array()
        exchange(chunkType, payload)?.let { if (it != 0) return it } ?: return null
        offset = end
        progress(offset * 100 / data.size)
    }
    val crc = CRC32().apply { update(data) }.value
    return exchange(endType, le32(crc.toInt()))
}

private fun uuid(number: Int) = UUID.fromString("484c420$number-a2a6-4b47-9120-a23a17b62137")
private fun Byte.number() = toInt() and 0xff
private fun ByteArray.le16(offset: Int) = this[offset].number() or (this[offset + 1].number() shl 8)
private fun ByteArrayOutputStream.le16(value: Int) {
    write(value and 0xff)
    write(value shr 8)
}
private fun le32(value: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
private fun ByteArrayOutputStream.le32(value: Int) {
    write(value and 0xff); write(value shr 8 and 0xff); write(value shr 16 and 0xff); write(value shr 24 and 0xff)
}

/** Same text as the app card's subtitle, so the console card matches the phone exactly. */
private fun modelLabel(device: LightDevice): String = when {
    device.model != null -> device.model
    device.lydAddress != null -> device.currentLydModel().model
    else -> device.brand.displayName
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
        val name = prefix + device.name.ifBlank { "${device.brand.name} ${index + 1}" }
        le16(index + 1)
        write(Capability.entries.filter(device::supports).sumOf { 1 shl it.ordinal })
        le16(device.minKelvin)
        le16(device.maxKelvin)
        write(consoleText(name))
        write(consoleText(modelLabel(device)))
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
