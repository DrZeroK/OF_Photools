package com.zerok.lighthub.nikon

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.GattSession
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom

internal data class NikonCandidate(val address: String, val name: String, val identity: Int? = null)
internal data class NikonCamera(val name: String, val device: Int, val nonce: Int, val serial: String)

private const val TAG = "NikonPairing"

/** Nikon pads the local name to a fixed field; drop the NULs so lists and saved prefs read cleanly. */
internal fun cleanCameraName(raw: String?): String =
    raw?.trim { it == '\u0000' || it.isWhitespace() }.orEmpty()

/** Classic discovery names can differ from the BLE name: spaces, truncation, serial suffix. */
internal fun nikonClassicNameMatches(foundName: String?, bleName: String?, serial: String): Boolean {
    val found = foundName?.trim().orEmpty()
    if (found.isEmpty()) return false
    val target = bleName?.trim().orEmpty()
    if (target.isNotEmpty()) {
        val plain = found.filter(Char::isLetterOrDigit)
        if (plain.isNotEmpty() && plain.equals(target.filter(Char::isLetterOrDigit), ignoreCase = true)) return true
        val a = found.lowercase()
        val b = target.lowercase()
        val (shorter, longer) = if (a.length <= b.length) a to b else b to a
        if (shorter.length >= 4 && longer.startsWith(shorter)) return true
    }
    return serial.length >= 5 && serial.all(Char::isLetterOrDigit) && found.endsWith(serial, ignoreCase = true)
}

@SuppressLint("MissingPermission")
internal class NikonConnection(private val context: Context) {
    private val ble = BleClient(context)
    private val random = SecureRandom()

    fun pairingCandidates() = scan(null)

    fun remoteCandidates(identity: Int? = null) = scan(identity, remote = true)

    private fun scan(
        identity: Int?,
        remote: Boolean = false,
        savedName: String? = null,
        serial: String = "",
    ) = callbackFlow {
        val scanner = ble.requireEnabled().bluetoothLeScanner ?: error("无法启动相机蓝牙扫描")
        val filter = when {
            identity == null -> ScanFilter.Builder().setServiceUuid(ParcelUuid(NikonProtocol.SERVICE)).build()
            remote -> ScanFilter.Builder().setManufacturerData(NikonProtocol.COMPANY, byteArrayOf()).build()
            // Reconnect ads may drop the service UUID or the manufacturer data; match by name instead.
            else -> null
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val record = result.scanRecord ?: return
                val name = cleanCameraName(record.deviceName ?: result.device.name)
                val advertised = NikonProtocol.advertisedIdentity(record.getManufacturerSpecificData(NikonProtocol.COMPANY))
                if (identity != null && !remote && (advertised != null || name?.contains("Z_f", true) == true)) {
                    Log.i(TAG, "scan name=$name addr=${result.device.address} connectable=${result.isConnectable} " +
                        "advertised=$advertised raw=${record.bytes.joinToString(" ") { "%02X".format(it) }}")
                }
                if (!result.isConnectable) return
                if (remote && ParcelUuid(NikonProtocol.SERVICE) !in record.serviceUuids.orEmpty()) return
                val matches = when {
                    identity == null -> record.manufacturerSpecificData.size() == 0
                    remote -> advertised == identity
                    // The advertised id is the controller identity the camera expects now,
                    // which can differ from ours after SnapBridge or a skipped classic bond.
                    else -> nikonClassicNameMatches(name, savedName, serial) || (advertised != null && advertised == identity)
                }
                if (matches) {
                    if (remote || !name.isNullOrBlank() || identity != null) {
                        trySend(NikonCandidate(result.device.address, name.orEmpty(), advertised))
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("相机扫描失败（$errorCode）"))
            }
        }
        scanner.startScan(filter?.let { listOf(it) }, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        awaitClose { scanner.stopScan(callback) }
    }

    // The camera saves the remote as identity plus nonce and drops a reconnect whose nonce differs.
    suspend fun openRemote(candidate: NikonCandidate, identity: Int, nonce: Int): GattSession {
        val session = ble.connect(ble.device(candidate.address), NikonProtocol.SERVICE, REMOTE_BUTTON, REMOTE_STATUS)
        try {
            coroutineScope {
                val stages = Channel<ByteArray>(2)
                val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                    session.characteristicUpdates.collect { (uuid, value) ->
                        if (uuid == REMOTE_PAIR && value.size == 17) stages.trySend(value)
                    }
                }
                try {
                    session.subscribe(REMOTE_STATUS, indications = true)
                    session.subscribe(REMOTE_PAIR, indications = true)
                    suspend fun exchange(request: ByteArray, expected: Int) {
                        check(session.writeConfirmed(REMOTE_PAIR, request) == true) { "相机未确认蓝牙握手。" }
                        val reply = withTimeoutOrNull(4_000) { stages.receive() } ?: error("相机未响应。请检查 ML-L7 遥控模式。")
                        check(NikonRemoteWire.accepts(reply, expected)) { "相机返回了意外的 ML-L7 握手。" }
                    }
                    exchange(NikonRemoteWire.hello(identity, nonce), 2)
                    exchange(ByteArray(17).apply { this[0] = 3 }, 4)
                } finally {
                    collector.cancel()
                }
            }
            return session
        } catch (error: Throwable) {
            session.close()
            throw error
        }
    }

    suspend fun pair(
        candidate: NikonCandidate,
        awaitingConfirmation: () -> Unit,
        onMessage: (String) -> Unit = {},
    ): NikonCamera {
        val camera = NikonCamera(candidate.name, random.nextInt() and -256 or 1, random.nextInt(), "")
        val (session, serial) = open(candidate.address, camera)
        session.close()
        awaitingConfirmation()
        // The camera only becomes classic-discoverable after the BLE link drops.
        delay(1_200)
        val bonded = withTimeoutOrNull(90_000) { classicBond(candidate, serial, onMessage).first() } ?: false
        check(bonded) {
            "相机配对未完成：没有完成经典蓝牙绑定。请让相机保持在「连接至智能设备 → 配对 → 开始配对」，" +
                "并在手机系统蓝牙设置里删除这台相机的旧配对后重试。"
        }
        return camera.copy(serial = serial)
    }

    suspend fun reconnect(camera: NikonCamera): GattSession {
        val candidate = withTimeoutOrNull(25_000) {
            scan(camera.device, savedName = camera.name, serial = camera.serial).first()
        } ?: error("未找到已配对相机。请唤醒相机蓝牙并选中 LightHub。")
        Log.i(TAG, "reconnect ${candidate.address} name=${candidate.name} " +
            "advertised=${candidate.identity} saved=${camera.device}")
        val adopted = candidate.identity?.let { camera.copy(device = it) } ?: camera
        return open(candidate.address, adopted).first
    }

    private suspend fun open(address: String, camera: NikonCamera): Pair<GattSession, String> {
        val session = ble.connect(ble.device(address), NikonProtocol.SERVICE, NikonProtocol.PAIR, NikonProtocol.STATUS)
        try {
            val mtu = session.requestMtu(64)
            check(mtu >= 44) { "相机蓝牙连接未协商出发送定位所需的 MTU。" }
            val serial = exchange(session, camera)
            return session to serial
        } catch (error: Throwable) {
            session.close()
            throw error
        }
    }

    private suspend fun exchange(session: GattSession, camera: NikonCamera): String = coroutineScope {
        val stages = Channel<ByteArray>(2)
        val status = Channel<Unit>(1)
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            session.characteristicUpdates.collect { (uuid, data) ->
                when (uuid) {
                    NikonProtocol.PAIR -> if (data.size == 17) stages.trySend(data)
                    NikonProtocol.STATUS -> if (data.size >= 2 && data[0] == 1.toByte() && data[1] == 0.toByte()) {
                        status.trySend(Unit)
                    }
                }
            }
        }
        try {
            session.subscribe(NikonProtocol.PAIR, indications = true)
            session.subscribe(NikonProtocol.STATUS, indications = false)
            val hello = NikonProtocol.stage1(random.nextLong(), camera.device, camera.nonce)
            check(session.writeConfirmed(NikonProtocol.PAIR, hello) == true) { "相机未确认握手请求。" }
            val challenge = withTimeoutOrNull(8_000) { stages.receive() }
                ?: error("相机未接受 LightHub。请在相机上选择开始配对或选中 LightHub。")
            val reply = NikonProtocol.stage3(hello, challenge) ?: error("相机握手校验失败。")
            check(session.writeConfirmed(NikonProtocol.PAIR, reply) == true) { "相机未确认握手应答。" }
            val confirmation = withTimeoutOrNull(8_000) { stages.receive() }
                ?: error("未收到相机握手确认。")
            check(confirmation[0] == 4.toByte()) { "相机返回了未知配对阶段。" }
            val serial = confirmation.copyOfRange(9, 17).toString(Charsets.US_ASCII).trimEnd('\u0000', ' ')
            check(serial.isNotBlank() && (camera.serial.isBlank() || camera.serial == serial)) { "相机标识与绑定记录不符。" }
            withTimeoutOrNull(2_000) { status.receive() }
            val name = "LightHub".toByteArray(Charsets.US_ASCII).copyOf(32)
            // Some bodies switch modes before acknowledging ID. Classic bonding or GEO confirms progress.
            check(session.writeConfirmed(NikonProtocol.ID, name) != false) { "相机拒绝 LightHub 的设备名称。" }
            serial
        } finally {
            collector.cancel()
        }
    }

    private fun classicBond(
        candidate: NikonCandidate,
        serial: String,
        onMessage: (String) -> Unit,
    ) = callbackFlow {
        val adapter = ble.requireEnabled()
        // Reusing an old bond leaves the camera waiting for the classic pairing step, so re-pair.
        adapter.bondedDevices.orEmpty()
            .firstOrNull { nikonClassicNameMatches(it.name, candidate.name, serial) }
            ?.let { old ->
                Log.i(TAG, "remove stale bond ${old.address} (${old.name}) before pairing")
                onMessage("检测到这台相机的旧蓝牙配对，正在删除并重新配对。")
                removeBondCompat(old)
                delay(1_200)
            }
        var target: BluetoothDevice? = null
        var done = false
        var attempts = 0
        var restart: Job? = null

        fun finish(bonded: Boolean) {
            if (done) return
            done = true
            trySend(bonded)
            channel.close()
        }

        fun startDiscovery() {
            if (done) return
            if (adapter.isDiscovering || adapter.startDiscovery()) return
            restart?.cancel()
            restart = launch {
                delay(2_000)
                startDiscovery()
            }
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> if (!done && target == null) {
                        restart?.cancel()
                        restart = launch {
                            delay(1_000)
                            startDiscovery()
                        }
                    }
                    BluetoothDevice.ACTION_FOUND -> {
                        if (done || target != null) return
                        val found = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                            ?: return
                        if (found.type == BluetoothDevice.DEVICE_TYPE_LE) return
                        val name = found.name ?: intent.getStringExtra(BluetoothDevice.EXTRA_NAME)
                        if (found.address != candidate.address && !nikonClassicNameMatches(name, candidate.name, serial)) return
                        Log.i(TAG, "classic camera ${found.address} name=$name bond=${found.bondState}")
                        target = found
                        adapter.cancelDiscovery()
                        when (found.bondState) {
                            BluetoothDevice.BOND_BONDED -> finish(true)
                            BluetoothDevice.BOND_BONDING -> Unit
                            else -> if (!found.createBond()) {
                                attempts++
                                Log.w(TAG, "createBond failed ($attempts)")
                                target = null
                                if (attempts >= 3) finish(false) else {
                                    restart?.cancel()
                                    restart = launch {
                                        delay(3_000)
                                        startDiscovery()
                                    }
                                }
                            } else attempts = 0
                        }
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        val changed = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                            ?: return
                        val bonded = target ?: return
                        if (changed.address != bonded.address) return
                        when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)) {
                            BluetoothDevice.BOND_BONDED -> finish(true)
                            BluetoothDevice.BOND_NONE -> finish(false)
                        }
                    }
                    BluetoothDevice.ACTION_PAIRING_REQUEST -> {
                        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                            ?: return
                        if (device.address != target?.address) return
                        val key = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, 0)
                        Log.i(TAG, "pairing request ${device.address} key=$key " +
                            "variant=${intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, 0)}")
                        if (key != 0) onMessage("相机配对码 ${String.format(java.util.Locale.US, "%06d", key)}" +
                            " · 请在手机上确认与相机显示的 6 位数字一致。")
                    }
                }
            }
        }
        val actions = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
        }
        ContextCompat.registerReceiver(context, receiver, actions, ContextCompat.RECEIVER_EXPORTED)
        try {
            startDiscovery()
            awaitClose()
        } finally {
            restart?.cancel()
            context.unregisterReceiver(receiver)
            if (adapter.isDiscovering) adapter.cancelDiscovery()
        }
    }

    private fun removeBondCompat(device: BluetoothDevice): Boolean = try {
        BluetoothDevice::class.java.getMethod("removeBond").invoke(device) as? Boolean ?: false
    } catch (e: Exception) {
        Log.w(TAG, "removeBond failed: ${e.message}")
        false
    }
}
