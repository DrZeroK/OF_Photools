package com.zerok.lighthub.ble

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.SystemClock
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

class ConsoleRelay(context: Context, private val repository: DeviceRepository, private val scope: CoroutineScope) {
    private val ble = BleClient(context.applicationContext)
    private val location = context.getSystemService(LocationManager::class.java)
    private var job: Job? = null
    private var sendLocation: (suspend (ByteArray) -> Unit)? = null
    private val _status = MutableStateFlow("连接小灯控台")
    val status = _status.asStateFlow()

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
                        suspend fun reply(type: Int, payload: ByteArray) = outgoing.withLock {
                            val frame = consoleFrame(type, ++sequence, payload)
                            for (offset in frame.indices step 18) {
                                val part = frame.copyOfRange(offset, minOf(offset + 18, frame.size))
                                session.writeNoResponse(byteArrayOf(offset.toByte(), (offset shr 8).toByte()) + part)
                            }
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
                                            sendLocation = { reply(7, it) }
                                        }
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
                    sendLocation = null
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
