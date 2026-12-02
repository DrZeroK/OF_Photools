package com.zerok.lighthub.ble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.LocationManager
import android.net.Uri
import android.os.SystemClock
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.data.DeviceRepository
import com.zerok.lighthub.driver.nanlink.NanlinkProtocol
import com.zerok.lighthub.mesh.nordic.NordicMeshStack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

class ConsoleRelay(context: Context, private val repository: DeviceRepository, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val ble = BleClient(app)
    private val location = context.getSystemService(LocationManager::class.java)
    private var job: Job? = null
    private var sendLocation: (suspend (ByteArray) -> Unit)? = null
    private var sendPicture: (suspend (ByteArray) -> Boolean)? = null
    private val _status = MutableStateFlow("连接小灯控台")
    val status = _status.asStateFlow()

    /** Keys for a SIG Mesh lamp provisioned into LightHub's network, so the console can drive it alone. */
    private fun meshBlock(device: LightDevice): ByteArray? {
        val profile = NordicMeshStack.VendorProfile.forBrand(device.brand) ?: return null
        val unicast = device.meshAddress ?: return null
        val credentials = NordicMeshStack.get(app).consoleCredentials(unicast, profile) ?: return null
        val nanlink = if (device.brand == Brand.NANLINK) {
            runCatching { NanlinkProtocol.fromUuid(credentials.uuid) }.getOrNull() ?: return null
        } else {
            null
        }
        return meshBlock(credentials, nanlink)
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
                    coroutineScope {
                        var bytes = byteArrayOf()
                        var sequence = 0
                        val outgoing = Mutex()
                        val acks = Channel<Pair<Int, Int>>(Channel.UNLIMITED)
                        // Each write carries a 2-byte offset; a larger MTU only speeds up picture upload.
                        val step = (session.requestMtu(247) - 5).coerceIn(18, 240)
                        suspend fun reply(type: Int, payload: ByteArray): Int = outgoing.withLock {
                            sequence = (sequence + 1) and 0xff
                            val frame = consoleFrame(type, sequence, payload)
                            for (offset in frame.indices step step) {
                                val part = frame.copyOfRange(offset, minOf(offset + step, frame.size))
                                session.writeNoResponse(byteArrayOf(offset.toByte(), (offset shr 8).toByte()) + part)
                            }
                            sequence
                        }
                        suspend fun call(type: Int, payload: ByteArray, timeoutMs: Long): Boolean {
                            val sent = reply(type, payload)
                            return withTimeoutOrNull(timeoutMs) {
                                var result: Boolean? = null
                                while (result == null) {
                                    val (seq, code) = acks.receive()
                                    if (seq == sent) result = code == 0
                                }
                                result
                            } ?: false
                        }
                        val receiver = launch(start = CoroutineStart.UNDISPATCHED) {
                            var hello = false
                            var lamps = emptyList<LightDriver>()
                            var watchers: Job? = null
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
                                            sendLocation = { reply(7, it) }
                                            sendPicture = { jpeg ->
                                                uploadPicture(jpeg) { type, data, ms -> call(type, data, ms) }
                                            }
                                        }
                                        6 -> if (payload.size == 2) acks.trySend(payload[0].number() to payload[1].number())
                                        8 -> if (hello && payload.isEmpty()) {
                                            val devices = repository.drivers.value.map { it.device }
                                            if (devices.isEmpty()) reply(9, byteArrayOf(0, 0))
                                            devices.forEachIndexed { index, device ->
                                                reply(9, syncRecord(index, devices.size, device, meshBlock(device)))
                                            }
                                        }
                                        2 -> if (hello && payload.isEmpty()) {
                                            lamps = repository.drivers.value.filter { it.device.supports(Capability.BRIGHTNESS) }
                                                .sortedByDescending { it.connectionState.value is ConnectionState.Connected }
                                                .take(12)
                                            reply(3, deviceList(lamps))
                                            lamps.forEachIndexed { index, driver -> reply(4, deviceState(index + 1, driver)) }
                                            // Protocol §3: push every later state change under the handle just assigned.
                                            watchers?.cancel()
                                            val listed = lamps
                                            watchers = launch {
                                                listed.forEachIndexed { index, driver ->
                                                    launch {
                                                        combine(driver.state, driver.connectionState) { _, _ ->
                                                            deviceState(index + 1, driver)
                                                        }.drop(1).distinctUntilChanged { a, b -> a.contentEquals(b) }
                                                            .collect { reply(4, it) }
                                                    }
                                                }
                                            }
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
                    sendLocation = null
                    sendPicture = null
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

    @SuppressLint("MissingPermission")
    fun shareLocation() {
        val send = sendLocation ?: return
        scope.launch {
            try {
                val now = SystemClock.elapsedRealtimeNanos()
                val fix = location?.getProviders(true).orEmpty()
                    .mapNotNull { location?.getLastKnownLocation(it) }
                    .filter { now - it.elapsedRealtimeNanos in 0..120_000_000_000L }
                    .maxByOrNull { it.elapsedRealtimeNanos }
                if (fix == null) {
                    _status.value = "暂无近期定位 · 请先开启手机定位"
                    return@launch
                }
                val payload = java.nio.ByteBuffer.allocate(12).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    .putInt((fix.latitude * 1e7).toInt()).putInt((fix.longitude * 1e7).toInt())
                    .putInt((fix.time / 1000L).toInt()).array()
                send(payload)
                _status.value = "定位已发往灯控台 · 点此断开"
            } catch (e: SecurityException) {
                _status.value = "请先授予手机定位权限"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value = "定位发送失败 · 点此断开"
            }
        }
    }

    /** Crops the picture to the 368×448 screen and sends it as the console's screensaver. */
    fun sendSaverImage(uri: Uri) {
        val send = sendPicture
        if (send == null) {
            _status.value = "请先连接小灯控台"
            return
        }
        scope.launch {
            try {
                _status.value = "正在发送屏保图片"
                val jpeg = withContext(Dispatchers.Default) { saverJpeg(app, uri) }
                _status.value = if (send(jpeg)) "屏保图片已发送 · 点此断开" else "屏保图片发送失败 · 点此断开"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value = "无法读取这张图片"
            }
        }
    }

    private suspend fun uploadPicture(jpeg: ByteArray, call: suspend (Int, ByteArray, Long) -> Boolean): Boolean {
        fun le32(value: Long) = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(value.toInt()).array()
        if (!call(0x0a, le32(jpeg.size.toLong()), 5_000)) return false
        for (offset in jpeg.indices step PICTURE_CHUNK) {
            val part = jpeg.copyOfRange(offset, minOf(offset + PICTURE_CHUNK, jpeg.size))
            if (!call(0x0b, le32(offset.toLong()) + part, 5_000)) return false
            _status.value = "正在发送屏保图片 ${(offset + part.size) * 100 / jpeg.size}%"
        }
        val crc = java.util.zip.CRC32().apply { update(jpeg) }.value
        return call(0x0c, le32(crc), 15_000)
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

private const val PICTURE_CHUNK = 480
private const val SAVER_WIDTH = 368
private const val SAVER_HEIGHT = 448

/** Centre-crops to the console screen and encodes a baseline JPEG under the 512 KB partition. */
internal fun saverJpeg(context: Context, uri: Uri): ByteArray {
    // Read the bounds first and subsample, so a 48 MP photo never decodes at full size.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("not an image")
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= SAVER_WIDTH && bounds.outHeight / (sample * 2) >= SAVER_HEIGHT) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw IllegalArgumentException("not an image")
    val scale = maxOf(SAVER_WIDTH.toFloat() / source.width, SAVER_HEIGHT.toFloat() / source.height)
    val width = (SAVER_WIDTH / scale).toInt().coerceAtMost(source.width)
    val height = (SAVER_HEIGHT / scale).toInt().coerceAtMost(source.height)
    val cropped = Bitmap.createBitmap(source, (source.width - width) / 2, (source.height - height) / 2, width, height)
    val screen = Bitmap.createScaledBitmap(cropped, SAVER_WIDTH, SAVER_HEIGHT, true)
    var quality = 90
    while (true) {
        val out = ByteArrayOutputStream()
        screen.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (out.size() <= 480_000 || quality <= 40) return out.toByteArray()
        quality -= 10
    }
}

/**
 * Sync record (type 9): index · total · brand · caps · min K · max K · address · MODE2 CH · group · name,
 * then the [meshBlock] for SIG Mesh lamps.
 */
internal fun syncRecord(index: Int, total: Int, device: LightDevice, mesh: ByteArray? = null) = ByteArrayOutputStream().apply {
    fun text(value: String) {
        val bytes = utf8Prefix(value, 60)
        write(bytes.size)
        write(bytes)
    }
    write(index)
    write(total.coerceAtMost(255))
    text(device.brand.name)
    write(Capability.entries.filter(device::supports).sumOf { 1 shl it.ordinal })
    le16(device.minKelvin)
    le16(device.maxKelvin)
    text(device.address)
    write(device.lydAddress?.channel ?: 0)
    write(device.lydAddress?.group?.minus('A') ?: 0)
    text(device.name)
    mesh?.let { write(it) }
}.toByteArray()

/**
 * SyncDevice mesh block (43 bytes): element · AppKey · NetKey · IV index (u32) · console unicast ·
 * NANLINK channel · NANLINK flags (bit 0 light type, bit 1 wand). Integers little-endian.
 */
internal fun meshBlock(credentials: NordicMeshStack.ConsoleCredentials, nanlink: NanlinkProtocol?) =
    ByteArrayOutputStream().apply {
        le16(credentials.element)
        write(credentials.appKey)
        write(credentials.netKey)
        le16(credentials.ivIndex and 0xffff)
        le16(credentials.ivIndex ushr 16)
        le16(NordicMeshStack.CONSOLE_UNICAST)
        le16(nanlink?.channel ?: 0)
        write((nanlink?.lightType ?: 0) and 1 or if (nanlink?.wandCctMode == true) 2 else 0)
    }.toByteArray()

/** The longest UTF-8 prefix of [text] within [limit] bytes, never splitting a character. */
internal fun utf8Prefix(text: String, limit: Int): ByteArray {
    val bytes = text.trim().encodeToByteArray()
    if (bytes.size <= limit) return bytes
    var end = limit
    while (end > 0 && (bytes[end].toInt() and 0xc0) == 0x80) end--
    return bytes.copyOfRange(0, end)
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
        // The console font covers GB2312, so names keep their Chinese characters.
        val name = utf8Prefix(prefix + device.name.trim().ifBlank { "${device.brand.name} ${index + 1}" }, 38)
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
