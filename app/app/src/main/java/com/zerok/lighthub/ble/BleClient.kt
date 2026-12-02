package com.zerok.lighthub.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BleUnavailableException(message: String) : Exception(message)

private const val TAG = "LightHub"

private fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it) }

private val CCC_DESCRIPTOR_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private val FFF0_UUID: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")

/** A BLE peripheral that looks like one of the supported lamp modules. */
data class DiscoveredDevice(val name: String, val address: String, val rssi: Int)

class BleClient(private val context: Context) {

    private val adapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun requireEnabled(): BluetoothAdapter {
        val adapter = adapter ?: throw BleUnavailableException("此设备没有蓝牙")
        if (!adapter.isEnabled) throw BleUnavailableException("请先打开蓝牙")
        return adapter
    }

    /** Scans until a device advertising [serviceUuid] is found; if [mac] is set, only that device matches. */
    @SuppressLint("MissingPermission")
    suspend fun scan(serviceUuid: UUID, mac: String? = null, timeoutMs: Long = 15_000): BluetoothDevice =
        scan(timeoutMs) { result ->
            val matchesUuid = result.scanRecord?.serviceUuids?.any { it.uuid == serviceUuid } == true
            (mac.isNullOrEmpty() || result.device.address.equals(mac, ignoreCase = true)) && matchesUuid
        }

    /** Scans for a connectable device whose name starts with any of [namePrefixes] (LEDLYD: BF / BSC). */
    @SuppressLint("MissingPermission")
    suspend fun scanByName(namePrefixes: List<String>, mac: String? = null, timeoutMs: Long = 15_000): BluetoothDevice =
        scan(timeoutMs) { result ->
            if (!result.isConnectable) return@scan false
            val name = (result.scanRecord?.deviceName ?: result.device.name) ?: return@scan false
            if (!mac.isNullOrEmpty() && !result.device.address.equals(mac, ignoreCase = true)) return@scan false
            namePrefixes.any { name.trim().startsWith(it) }
        }

    @SuppressLint("MissingPermission")
    private suspend fun scan(timeoutMs: Long, matches: (ScanResult) -> Boolean): BluetoothDevice {
        val scanner = requireEnabled().bluetoothLeScanner ?: throw BleUnavailableException("无法启动 BLE 扫描")
        val results: Flow<BluetoothDevice> = callbackFlow {
            val callback = object : ScanCallback() {
                val seen = mutableSetOf<String>()

                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (seen.add(result.device.address)) {
                        val record = result.scanRecord
                        Log.i(
                            TAG, "scan ${result.device.address} rssi=${result.rssi} name=${record?.deviceName} " +
                                "uuids=${record?.serviceUuids} mfg=${record?.manufacturerSpecificData?.let { d -> (0 until d.size()).joinToString { "${d.keyAt(it)}:" + hex(d.valueAt(it)) } }} " +
                                "raw=${hex(record?.bytes ?: byteArrayOf())}"
                        )
                    }
                    if (matches(result)) trySend(result.device)
                }

                override fun onScanFailed(errorCode: Int) {
                    close(BleUnavailableException("BLE 扫描失败: $errorCode"))
                }
            }
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, callback)
            awaitClose { scanner.stopScan(callback) }
        }
        return withTimeoutOrNull(timeoutMs) { results.first() }
            ?: throw BleUnavailableException("未找到设备")
    }

    suspend fun connect(device: BluetoothDevice, serviceUuid: UUID, writeUuid: UUID, notifyUuid: UUID): GattSession =
        GattSession.connect(context, device, serviceUuid, writeUuid, notifyUuid)

    @SuppressLint("MissingPermission")
    fun device(mac: String): BluetoothDevice = requireEnabled().getRemoteDevice(mac)

    /** Collects supported lamp modules (LTF/LYD names, BF/BSC names, FFF0 service) for [timeoutMs]. */
    @SuppressLint("MissingPermission")
    suspend fun scanCandidates(timeoutMs: Long): List<DiscoveredDevice> {
        val scanner = requireEnabled().bluetoothLeScanner ?: throw BleUnavailableException("无法启动 BLE 扫描")
        val found = java.util.concurrent.ConcurrentHashMap<String, DiscoveredDevice>()
        val seen = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord
                val name = (record?.deviceName ?: result.device.name)?.trim().orEmpty()
                val uuids = record?.serviceUuids?.map { it.uuid }.orEmpty()
                if (seen.add(result.device.address)) {
                    Log.i(
                        TAG, "scan ${result.device.address} rssi=${result.rssi} name=$name uuids=$uuids " +
                            "sd=${record?.serviceData?.entries?.joinToString { (k, v) -> k.uuid.toString().substring(4, 8) + ":" + hex(v) }} " +
                            "raw=${hex(record?.bytes ?: byteArrayOf())}",
                    )
                }
                val supported = name.startsWith("BF") || name.startsWith("BSC") ||
                    name.startsWith("LTF_MWRGB") || name.startsWith("LYD_MWRGB") ||
                    FFF0_UUID in uuids
                if (supported && name.isNotEmpty()) {
                    found[result.device.address] = DiscoveredDevice(name, result.device.address, result.rssi)
                }
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, callback)
        try {
            delay(timeoutMs)
        } finally {
            scanner.stopScan(callback)
        }
        return found.values.sortedByDescending { it.rssi }
    }
}

private class GattCallbacks : BluetoothGattCallback() {
    val notifications = MutableSharedFlow<ByteArray>(extraBufferCapacity = 32)
    val characteristicUpdates = MutableSharedFlow<Pair<UUID, ByteArray>>(extraBufferCapacity = 32)
    val disconnected = MutableSharedFlow<Unit>(replay = 1)

    var pendingConnect: CancellableContinuation<BluetoothGatt>? = null
    var pendingDescriptor: CancellableContinuation<Boolean>? = null
    var pendingWrite: CancellableContinuation<Boolean>? = null
    var pendingConfirmed: Pair<UUID, CancellableContinuation<Boolean?>>? = null
    var pendingMtu: CancellableContinuation<Int>? = null

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
        Log.i(TAG, "gatt state ${g.device.address} status=$status newState=$newState")
        when (newState) {
            BluetoothProfile.STATE_CONNECTED -> g.discoverServices()
            BluetoothProfile.STATE_DISCONNECTED -> {
                disconnected.tryEmit(Unit)
                pendingConfirmed?.second?.takeIf { it.isActive }?.resume(null)
                pendingMtu?.takeIf { it.isActive }?.resume(0)
                pendingConnect?.takeIf { it.isActive }
                    ?.resumeWithException(BleUnavailableException("GATT 断开 (status $status)"))
            }
        }
    }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
        Log.i(TAG, "gatt ${g.device.address} status=$status " + g.services.joinToString { s ->
            "${s.uuid.toString().substring(4, 8)}[" + s.characteristics.joinToString { c ->
                c.uuid.toString().substring(4, 8) + "(p" + Integer.toHexString(c.properties) + ":" +
                    c.descriptors.joinToString { d -> d.uuid.toString().substring(4, 8) } + ")"
            } + "]"
        })
        val cont = pendingConnect?.takeIf { it.isActive } ?: return
        if (status == BluetoothGatt.GATT_SUCCESS) cont.resume(g)
        else cont.resumeWithException(BleUnavailableException("发现服务失败: $status"))
    }

    override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        pendingDescriptor?.takeIf { it.isActive }?.resume(status == BluetoothGatt.GATT_SUCCESS)
    }

    override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        Log.i(TAG, "write cb status=$status")
        pendingConfirmed?.let { (uuid, continuation) ->
            if (characteristic.uuid == uuid && continuation.isActive) {
                continuation.resume(status == BluetoothGatt.GATT_SUCCESS)
            }
        }
        pendingWrite?.takeIf { it.isActive }?.resume(status == BluetoothGatt.GATT_SUCCESS)
    }

    override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
        pendingMtu?.takeIf { it.isActive }?.resume(if (status == BluetoothGatt.GATT_SUCCESS) mtu else 0)
    }

    @Deprecated("Pre-API 33 signature")
    override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        @Suppress("DEPRECATION")
        onCharacteristicChanged(g, characteristic, characteristic.value?.copyOf() ?: return)
    }

    override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        notifications.tryEmit(value)
        characteristicUpdates.tryEmit(characteristic.uuid to value)
    }
}

class GattSession private constructor(
    val gatt: BluetoothGatt,
    private val writeCharacteristic: BluetoothGattCharacteristic,
    private val notifyCharacteristic: BluetoothGattCharacteristic?,
    private val callbacks: GattCallbacks,
) {
    val notifications: Flow<ByteArray> get() = callbacks.notifications
    val disconnected: Flow<Unit> get() = callbacks.disconnected
    internal val characteristicUpdates: Flow<Pair<UUID, ByteArray>> get() = callbacks.characteristicUpdates

    // Android GATT allows one outstanding operation, and callbacks keep one pending slot each.
    private val gattLock = Mutex()

    @SuppressLint("MissingPermission")
    suspend fun enableNotifications(): Unit = gattLock.withLock {
        val characteristic = notifyCharacteristic ?: return
        subscribe(characteristic, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE, required = false)
    }

    internal suspend fun subscribe(uuid: UUID, indications: Boolean) = gattLock.withLock {
        val value = if (indications) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        subscribe(characteristic(uuid), value, required = true)
    }

    private fun characteristic(uuid: UUID): BluetoothGattCharacteristic =
        writeCharacteristic.service.getCharacteristic(uuid)
            ?: throw BleUnavailableException("设备缺少所需的蓝牙特征")

    @SuppressLint("MissingPermission")
    private suspend fun subscribe(characteristic: BluetoothGattCharacteristic, value: ByteArray, required: Boolean) {
        Log.i(TAG, "notify char ${characteristic.uuid.toString().substring(4, 8)}")
        val ccc = characteristic.getDescriptor(CCC_DESCRIPTOR_UUID) ?: run {
            if (required) throw BleUnavailableException("设备缺少蓝牙订阅描述符")
            return
        }
        if (!gatt.setCharacteristicNotification(characteristic, true)) {
            throw BleUnavailableException("无法订阅通知")
        }
        val ok = withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine { cont ->
                callbacks.pendingDescriptor = cont
                @Suppress("DEPRECATION")
                ccc.value = value
                if (!gatt.writeDescriptor(ccc) && cont.isActive) cont.resume(false)
            }
        } ?: false
        callbacks.pendingDescriptor = null
        if (!ok) throw BleUnavailableException("写入 CCC 描述符失败")
    }

    @SuppressLint("MissingPermission")
    internal suspend fun requestMtu(bytes: Int): Int = gattLock.withLock {
        try {
            withTimeoutOrNull(5_000) {
                suspendCancellableCoroutine { cont ->
                    callbacks.pendingMtu = cont
                    if (!gatt.requestMtu(bytes)) cont.resume(0)
                }
            } ?: 0
        } finally {
            callbacks.pendingMtu = null
        }
    }

    @SuppressLint("MissingPermission")
    internal suspend fun writeConfirmed(uuid: UUID, bytes: ByteArray): Boolean? = gattLock.withLock {
        val target = characteristic(uuid)
        try {
            withTimeoutOrNull(5_000) {
                suspendCancellableCoroutine { cont ->
                    callbacks.pendingConfirmed = uuid to cont
                    val sent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(target, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        target.value = bytes
                        target.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(target)
                    }
                    if (!sent && cont.isActive) cont.resume(false)
                }
            }
        } finally {
            callbacks.pendingConfirmed = null
        }
    }

    /** WRITE_TYPE_NO_RESPONSE, suspending until the stack has accepted the write. */
    @SuppressLint("MissingPermission")
    suspend fun writeNoResponse(bytes: ByteArray): Unit = gattLock.withLock {
        var status = -1
        for (attempt in 1..3) {
            status = submit(bytes)
            if (status == BluetoothGatt.GATT_SUCCESS) return
            Log.w(TAG, "write attempt $attempt status=$status")
            delay(attempt * 20L)
        }
        throw BleUnavailableException("GATT 写入失败: $status")
    }

    private suspend fun submit(bytes: ByteArray): Int {
        @Suppress("DEPRECATION")
        val writeCharacteristic = writeCharacteristic
        var code = -1
        val accepted = withTimeoutOrNull(1_500) {
            suspendCancellableCoroutine { cont: CancellableContinuation<Boolean> ->
                callbacks.pendingWrite = cont
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    code = gatt.writeCharacteristic(writeCharacteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                    Log.i(TAG, "write submit status=$code")
                    if (code != BluetoothStatusCodes.SUCCESS && cont.isActive) cont.resume(false)
                } else {
                    @Suppress("DEPRECATION")
                    writeCharacteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    @Suppress("DEPRECATION")
                    writeCharacteristic.value = bytes
                    if (!gatt.writeCharacteristic(writeCharacteristic) && cont.isActive) cont.resume(false)
                }
            }
        } ?: true
        callbacks.pendingWrite = null
        return if (accepted) BluetoothGatt.GATT_SUCCESS else code
    }

    @SuppressLint("MissingPermission")
    fun close() {
        gatt.disconnect()
        gatt.close()
    }

    companion object {
        @SuppressLint("MissingPermission")
        suspend fun connect(
            context: Context,
            device: BluetoothDevice,
            serviceUuid: UUID,
            writeUuid: UUID,
            notifyUuid: UUID,
        ): GattSession {
            val callbacks = GattCallbacks()
            val gatt = withTimeoutOrNull(20_000) {
                suspendCancellableCoroutine { cont: CancellableContinuation<BluetoothGatt> ->
                    callbacks.pendingConnect = cont
                    val g = device.connectGatt(context, false, callbacks, BluetoothDevice.TRANSPORT_LE)
                    if (g == null && cont.isActive) cont.resumeWithException(BleUnavailableException("connectGatt 失败"))
                    cont.invokeOnCancellation { g?.close() }
                }
            } ?: throw BleUnavailableException("连接超时")

            val service = gatt.getService(serviceUuid)
            val write = service?.getCharacteristic(writeUuid)
            if (service == null || write == null) {
                gatt.close()
                throw BleUnavailableException("设备不支持所需的 GATT 服务")
            }
            Log.i(TAG, "session write=${write.uuid.toString().substring(4, 8)}(p${Integer.toHexString(write.properties)}) notify=${service.getCharacteristic(notifyUuid)?.uuid?.toString()?.substring(4, 8)}")
            return GattSession(gatt, write, service.getCharacteristic(notifyUuid), callbacks)
        }
    }
}
