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
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.GattSession
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom

internal data class NikonCandidate(val address: String, val name: String)
internal data class NikonCamera(val name: String, val device: Int, val nonce: Int, val serial: String)

@SuppressLint("MissingPermission")
internal class NikonConnection(private val context: Context) {
    private val ble = BleClient(context)
    private val random = SecureRandom()

    fun pairingCandidates() = scan(null)

    fun remoteCandidates(identity: Int? = null) = scan(identity, remote = true)

    private fun scan(identity: Int?, remote: Boolean = false) = callbackFlow {
        val scanner = ble.requireEnabled().bluetoothLeScanner ?: error("无法启动相机蓝牙扫描")
        val filter = ScanFilter.Builder().apply {
            if (identity == null) setServiceUuid(ParcelUuid(NikonProtocol.SERVICE))
            else setManufacturerData(NikonProtocol.COMPANY, byteArrayOf())
        }.build()
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val record = result.scanRecord ?: return
                if (!result.isConnectable) return
                if (remote && ParcelUuid(NikonProtocol.SERVICE) !in record.serviceUuids.orEmpty()) return
                val matches = if (identity == null) {
                    record.manufacturerSpecificData.size() == 0
                } else {
                    NikonProtocol.advertisedIdentity(record.getManufacturerSpecificData(NikonProtocol.COMPANY)) == identity
                }
                if (matches) {
                    val name = record.deviceName ?: result.device.name
                    if (remote || !name.isNullOrBlank() || identity != null) {
                        trySend(NikonCandidate(result.device.address, name.orEmpty()))
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("相机扫描失败（$errorCode）"))
            }
        }
        scanner.startScan(listOf(filter), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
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

    suspend fun pair(candidate: NikonCandidate, awaitingConfirmation: () -> Unit): NikonCamera {
        val camera = NikonCamera(candidate.name, random.nextInt() and -256 or 1, random.nextInt(), "")
        val (session, serial) = open(candidate.address, camera)
        session.close()
        awaitingConfirmation()
        val bonded = withTimeoutOrNull(90_000) { classicBond(candidate, serial).first() } ?: false
        check(bonded) { "相机配对未完成。请比较手机与相机上的数字并确认。" }
        return camera.copy(serial = serial)
    }

    suspend fun reconnect(camera: NikonCamera, justPairedAddress: String?): GattSession {
        if (justPairedAddress != null) {
            return open(justPairedAddress, camera).first
        }
        val candidate = withTimeoutOrNull(25_000) { scan(camera.device).first() }
            ?: error("未找到已配对相机。请开启相机蓝牙并选中 LightHub。")
        return open(candidate.address, camera).first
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

    private fun classicBond(candidate: NikonCandidate, serial: String) = callbackFlow {
        val adapter = ble.requireEnabled()
        var target: BluetoothDevice? = null
        var started = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> if (target == null && started) {
                        if (!adapter.startDiscovery()) trySend(false)
                    }
                    BluetoothDevice.ACTION_FOUND -> {
                        if (target != null) return
                        val found = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                            ?: return
                        val name = found.name ?: intent.getStringExtra(BluetoothDevice.EXTRA_NAME)
                        val matchesName = name?.filter(Char::isLetterOrDigit)
                            .equals(candidate.name.filter(Char::isLetterOrDigit), ignoreCase = true)
                        val matchesSerial = serial.length >= 5 && serial.all(Char::isLetterOrDigit) &&
                            name?.endsWith(serial, ignoreCase = true) == true
                        if (found.type == BluetoothDevice.DEVICE_TYPE_LE ||
                            (found.address != candidate.address && !matchesName && !matchesSerial)) return
                        target = found
                        adapter.cancelDiscovery()
                        if (found.bondState == BluetoothDevice.BOND_BONDED) trySend(true)
                        else if (found.bondState != BluetoothDevice.BOND_BONDING && !found.createBond()) trySend(false)
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        val changed = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        val bondedDevice = target ?: return
                        if (changed?.address != bondedDevice.address) return
                        when (bondedDevice.bondState) {
                            BluetoothDevice.BOND_BONDED -> trySend(true)
                            BluetoothDevice.BOND_NONE -> trySend(false)
                        }
                    }
                }
            }
        }
        val actions = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, actions, ContextCompat.RECEIVER_EXPORTED)
        try {
            started = adapter.startDiscovery()
            if (!started) trySend(false)
            awaitClose()
        } finally {
            context.unregisterReceiver(receiver)
            if (started) adapter.cancelDiscovery()
        }
    }
}
