package com.zerok.lighthub.mesh.nordic

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.util.Log
import com.zerok.lighthub.ble.BleUnavailableException
import com.zerok.lighthub.core.model.Brand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import no.nordicsemi.android.mesh.ApplicationKey
import no.nordicsemi.android.mesh.MeshManagerApi
import no.nordicsemi.android.mesh.MeshManagerCallbacks
import no.nordicsemi.android.mesh.MeshNetwork
import no.nordicsemi.android.mesh.MeshProvisioningStatusCallbacks
import no.nordicsemi.android.mesh.MeshStatusCallbacks
import no.nordicsemi.android.mesh.provisionerstates.ProvisioningState
import no.nordicsemi.android.mesh.provisionerstates.UnprovisionedMeshNode
import no.nordicsemi.android.mesh.transport.ConfigAppKeyAdd
import no.nordicsemi.android.mesh.transport.ConfigAppKeyStatus
import no.nordicsemi.android.mesh.transport.ConfigCompositionDataGet
import no.nordicsemi.android.mesh.transport.ConfigCompositionDataStatus
import no.nordicsemi.android.mesh.transport.ConfigModelAppBind
import no.nordicsemi.android.mesh.transport.ConfigModelAppStatus
import no.nordicsemi.android.mesh.transport.ConfigStatusMessage
import no.nordicsemi.android.mesh.transport.ControlMessage
import no.nordicsemi.android.mesh.transport.MeshMessage
import no.nordicsemi.android.mesh.transport.ProvisionedMeshNode
import no.nordicsemi.android.mesh.transport.ProxyConfigAddAddressToFilter
import no.nordicsemi.android.mesh.transport.ProxyConfigFilterStatus
import no.nordicsemi.android.mesh.transport.ProxyConfigSetFilterType
import no.nordicsemi.android.mesh.transport.VendorModelMessageStatus
import no.nordicsemi.android.mesh.transport.VendorModelMessageUnacked
import no.nordicsemi.android.mesh.utils.AddressArray
import no.nordicsemi.android.mesh.utils.ProxyFilterType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Minimal SIG Mesh provisioner/proxy client on top of the Nordic mesh library.
 *
 * LightHub owns its own mesh network and keys,
 * so lamps provisioned here belong to LightHub and can no longer be controlled by the
 * vendor app unless they are reset and re-provisioned there.
 */
class NordicMeshStack private constructor(private val context: Context) {

    data class Beacon(val uuid: UUID, val name: String, val address: String, val rssi: Int)

    /**
     * 厂商模型定位。modelIdentifier 按 Nordic 的约定是 `company << 16 | model`，
     * opcode 只放低字节（上到线上的三字节 opcode = company << 8 | opcode）。
     */
    data class VendorProfile(
        val label: String,
        val companyIdentifier: Int,
        val modelIdentifier: Int,
        val opcode: Int,
    ) {
        companion object {
            val NANLINK = VendorProfile("NANLINK", 0x1111, 0x11111111, 0xC1)
            val GODOX = VendorProfile("Godox", 0x0211, 0x02110211, 0xF0)
            val AMARAN = VendorProfile("amaran", 0x0211, 0x02110211, 0x26)
            val LUMIN = VendorProfile("Lumin", 0xAE86, 0xAE86AE86.toInt(), 0xC0)
            val JINBEI = VendorProfile("Jinbei", 0x005D, 0x005D005D, 0xCA)
            val VILTROX = VendorProfile("Viltrox", 0x0002, 0x00020002, 0xC0)

            fun forBrand(brand: Brand): VendorProfile? = when (brand) {
                Brand.NANLINK -> NANLINK
                Brand.GODOX -> GODOX
                Brand.AMARAN -> AMARAN
                Brand.LUMIN -> LUMIN
                Brand.JINBEI -> JINBEI
                Brand.VILTROX -> VILTROX
                else -> null
            }
        }
    }

    /** What the console needs to reach one lamp on its own (console-protocol.md §6, SyncDevice mesh block). */
    class ConsoleCredentials(
        val element: Int,
        val appKey: ByteArray,
        val netKey: ByteArray,
        val ivIndex: Int,
        val uuid: String,
    )

    /** The element, AppKey and network keys [sendVendor] would use for [unicast]; null if not configured. */
    fun consoleCredentials(unicast: Int, profile: VendorProfile): ConsoleCredentials? {
        val meshNetwork = network ?: return null
        val node = meshNetwork.nodes.firstOrNull { it.unicastAddress == unicast } ?: return null
        val (element, appKey) = liveBinding(meshNetwork, unicast)?.let { (b, key) -> b.element to key }
            ?: run {
                val models = candidateModels(node, profile)
                val element = node.elements.values.firstOrNull { e -> models.any { it in e.meshModels } }
                    ?: return null
                val key = meshNetwork.appKeys.firstOrNull { it.keyIndex in boundAppKeyIndexes(node, profile) }
                    ?: return null
                element.elementAddress to key
            }
        val netKey = meshNetwork.netKeys.firstOrNull { it.keyIndex == appKey.boundNetKeyIndex } ?: return null
        return ConsoleCredentials(element, appKey.key, netKey.txNetworkKey, meshNetwork.ivIndex.transmitIvIndex, node.uuid)
    }

    data class VendorMessage(
        val source: Int,
        val companyIdentifier: Int,
        val opcode: Int,
        val params: ByteArray,
    )

    private val _vendorMessages = MutableSharedFlow<VendorMessage>(extraBufferCapacity = 64)
    val vendorMessages: SharedFlow<VendorMessage> = _vendorMessages.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val api = MeshManagerApi(context)

    var network: MeshNetwork? = null
        private set

    private val networkReady = CompletableDeferred<MeshNetwork>()

    private var gatt: BluetoothGatt? = null
    private var dataIn: BluetoothGattCharacteristic? = null
    private var serviceUuid: UUID? = null
    private var inUuid: UUID? = null
    private var outUuid: UUID? = null
    private var mtu = 23
    // One consumer keeps proxy SAR segments in order (separate launches could reorder them).
    private val writes = Channel<ByteArray>(Channel.UNLIMITED)

    private val _proxyConnected = MutableStateFlow(false)

    /** True while a proxy link is up and the lamp answered our proxy filter setup. */
    val proxyConnected: StateFlow<Boolean> = _proxyConnected.asStateFlow()

    private var connectDeferred: CompletableDeferred<Unit>? = null
    private var descriptorDeferred: CompletableDeferred<Boolean>? = null
    private var writeDeferred: CompletableDeferred<Boolean>? = null
    private var lastWrittenPdu: ByteArray? = null
    private var provisionDeferred: CompletableDeferred<ProvisionedMeshNode>? = null
    private val setupMutex = Mutex()

    private data class ConfigRequest(
        /** null accepts any source (proxy configuration replies). */
        val source: Int?,
        val accepts: (MeshMessage) -> Boolean,
        val reply: CompletableDeferred<MeshMessage> = CompletableDeferred(),
    )

    @Volatile
    private var configRequest: ConfigRequest? = null

    internal data class Binding(val element: Int, val model: Int, val appKeyIndex: Int)

    /**
     * What configureNode bound on each lamp. The library does not keep the composition/bindings on
     * the node record (seen on the 豌豆: bind succeeded, the node still had no models), so we persist
     * it ourselves; a restart then reconnects without re-running the configuration.
     */
    private val bindings = ConcurrentHashMap<Int, Binding>()
    private val bindingPrefs = context.getSharedPreferences("lighthub_mesh_bindings", Context.MODE_PRIVATE)

    private fun binding(unicast: Int): Binding? = bindings[unicast]
        ?: bindingPrefs.getString(unicast.toString(), null)?.let(::parseBinding)?.also { bindings[unicast] = it }

    private fun saveBinding(unicast: Int, binding: Binding) {
        bindings[unicast] = binding
        bindingPrefs.edit().putString(unicast.toString(), encodeBinding(binding)).apply()
    }

    private fun forgetBinding(unicast: Int) {
        bindings.remove(unicast)
        bindingPrefs.edit().remove(unicast.toString()).apply()
    }

    /** The saved binding, only if its AppKey still exists in our network. */
    private fun liveBinding(meshNetwork: MeshNetwork, unicast: Int): Pair<Binding, ApplicationKey>? {
        val b = binding(unicast) ?: return null
        val key = meshNetwork.appKeys.firstOrNull { it.keyIndex == b.appKeyIndex } ?: return null
        return b to key
    }

    /** Credentials the console needs to send vendor frames directly; null when the lamp is not ours / bound. */
    data class SyncCredentials(
        val element: Int,
        val appKey: ByteArray,
        val netKey: ByteArray,
        val ivIndex: Long,
        val uuid: String,
    )

    suspend fun syncCredentials(unicast: Int): SyncCredentials? {
        val meshNetwork = runCatching { ensureNetwork() }.getOrNull() ?: return null
        val bound = liveBinding(meshNetwork, unicast)?.first ?: return null
        val appKey = meshNetwork.appKeys.firstOrNull { it.keyIndex == bound.appKeyIndex } ?: return null
        val netKey = meshNetwork.netKeys.firstOrNull { it.keyIndex == appKey.boundNetKeyIndex }
            ?: meshNetwork.primaryNetworkKey ?: return null
        val node = meshNetwork.nodes.firstOrNull { it.unicastAddress == unicast }
        return SyncCredentials(
            element = bound.element,
            appKey = appKey.key,
            netKey = netKey.key,
            ivIndex = meshNetwork.ivIndex.ivIndex.toLong(),
            uuid = node?.uuid.orEmpty(),
        )
    }

    @Volatile
    var provisionStep: String = "空闲"
        private set

    @Volatile
    var provisionUuid: UUID? = null
        private set

    // ---------------------------------------------------------------- network

    private suspend fun ensureNetwork(): MeshNetwork {
        network?.let { return it }
        return withTimeoutOrNull(8_000) { networkReady.await() }
            ?: network
            ?: throw BleUnavailableException("mesh 网络未就绪")
    }

    private val managerCallbacks = object : MeshManagerCallbacks {
        override fun onNetworkLoaded(network: MeshNetwork) {
            this@NordicMeshStack.network = network
            if (!networkReady.isCompleted) networkReady.complete(network)
            Log.i(TAG, "mesh: network loaded (nodes=${network.nodes.size}, appKeys=${network.appKeys.size})")
        }

        override fun onNetworkUpdated(network: MeshNetwork) {
            this@NordicMeshStack.network = network
        }

        override fun onNetworkLoadFailed(error: String) {
            Log.w(TAG, "mesh: load failed: $error")
        }

        override fun onNetworkImported(network: MeshNetwork) {
            this@NordicMeshStack.network = network
            if (!networkReady.isCompleted) networkReady.complete(network)
        }

        override fun onNetworkImportFailed(error: String) {
            Log.w(TAG, "mesh: import failed: $error")
        }

        override fun sendProvisioningPdu(node: UnprovisionedMeshNode, pdu: ByteArray) {
            enqueueWrite(pdu)
        }

        override fun onMeshPduCreated(pdu: ByteArray) {
            enqueueWrite(pdu)
        }

        override fun getMtu(): Int = this@NordicMeshStack.mtu
    }

    private val provisioningCallbacks = object : MeshProvisioningStatusCallbacks {
        override fun onProvisioningStateChanged(node: UnprovisionedMeshNode, state: ProvisioningState.States, data: ByteArray?) {
            provisionStep = state.name
            Log.i(TAG, "mesh provisioning: $state")
            if (state == ProvisioningState.States.PROVISIONING_CAPABILITIES) {
                // The library requires identifyNode() first; once capabilities are in we continue.
                runCatching {
                    network?.let { net ->
                        // The library handed out our own source address (1) to a lamp once a stale
                        // node was removed; a lamp sharing the phone's address drops every reply.
                        val address = nextFreeUnicast(
                            net.selectedProvisioner?.provisionerAddress,
                            net.nodes.map { it.lastUnicastAddress },
                        )
                        net.assignUnicastAddress(address)
                    }
                    api.startProvisioning(node)
                }
                    .onFailure { provisionDeferred?.takeIf { d -> d.isActive }?.completeExceptionally(it) }
            }
        }

        override fun onProvisioningFailed(node: UnprovisionedMeshNode, state: ProvisioningState.States, data: ByteArray?) {
            val code = data?.getOrNull(2)?.toInt()?.and(0xFF)
            Log.w(TAG, "mesh provisioning failed at $state (code=$code)")
            provisionDeferred?.takeIf { it.isActive }?.completeExceptionally(
                BleUnavailableException("配网失败：$state（灯具错误码 ${code ?: "未知"}）"),
            )
        }

        override fun onProvisioningCompleted(node: ProvisionedMeshNode, state: ProvisioningState.States, data: ByteArray?) {
            Log.i(TAG, "mesh provisioned, unicast=${node.unicastAddress}")
            provisionDeferred?.takeIf { it.isActive }?.complete(node)
        }
    }

    private val statusCallbacks = object : MeshStatusCallbacks {
        override fun onTransactionFailed(dst: Int, hasIncompleteTimerExpired: Boolean) {
            Log.w(TAG, "mesh transaction failed dst=$dst timerExpired=$hasIncompleteTimerExpired")
        }

        override fun onUnknownPduReceived(src: Int, accessPayload: ByteArray) {
            Log.i(TAG, "mesh unknown pdu from $src: ${accessPayload.toHex()}")
        }

        override fun onBlockAcknowledgementProcessed(dst: Int, message: ControlMessage) = Unit

        override fun onBlockAcknowledgementReceived(src: Int, message: ControlMessage) = Unit

        override fun onHeartbeatMessageReceived(src: Int, message: ControlMessage) = Unit

        override fun onMeshMessageProcessed(dst: Int, meshMessage: MeshMessage) {
            Log.i(TAG, "mesh message processed dst=$dst ${meshMessage.javaClass.simpleName}")
        }

        override fun onMeshMessageReceived(src: Int, meshMessage: MeshMessage) {
            Log.i(TAG, "mesh message from $src: ${meshMessage.javaClass.simpleName}")
            if (meshMessage is VendorModelMessageStatus) {
                _vendorMessages.tryEmit(
                    VendorMessage(
                        source = src,
                        companyIdentifier = meshMessage.companyIdentifier,
                        opcode = meshMessage.opCode,
                        params = meshMessage.parameters ?: ByteArray(0),
                    ),
                )
            }
            val request = configRequest
            if (request != null && (request.source == null || request.source == src) && request.accepts(meshMessage)) {
                request.reply.complete(meshMessage)
            }
        }

        override fun onMessageDecryptionFailed(meshLayer: String?, errorMessage: String?) {
            Log.w(TAG, "mesh decrypt failed [$meshLayer] $errorMessage")
        }
    }

    // ---------------------------------------------------------------- scanning

    data class Provisioned(val name: String, val address: String, val rssi: Int, val unicast: Int)

    data class MeshScan(val unprovisioned: List<Beacon>, val provisioned: List<Provisioned>)

    @SuppressLint("MissingPermission")
    suspend fun scan(timeoutMs: Long = 8_000): MeshScan {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: throw BleUnavailableException("此设备没有蓝牙")
        if (!adapter.isEnabled) throw BleUnavailableException("请先打开蓝牙")
        val scanner = adapter.bluetoothLeScanner ?: throw BleUnavailableException("无法启动 BLE 扫描")
        val found = ConcurrentHashMap<String, Beacon>()
        val provisioned = ConcurrentHashMap<String, Provisioned>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord ?: return
                val services = record.serviceData
                val proxyData = services?.entries?.firstOrNull { it.key.uuid == PROXY_SERVICE }?.value
                if (proxyData != null) {
                    val meshNetwork = network ?: return
                    try {
                        val node = when {
                            api.isAdvertisedWithNodeIdentity(proxyData) ->
                                meshNetwork.nodes.firstOrNull { api.nodeIdentityMatches(it, proxyData) }
                            api.isAdvertisingWithNetworkIdentity(proxyData) && api.networkIdMatches(proxyData) -> {
                                // Feasycom puts the lamp's BLE address in the first six bytes of its UUID.
                                val mac = result.device.address.replace(":", "")
                                meshNetwork.nodes.lastOrNull {
                                    it.uuid.replace("-", "").startsWith(mac, ignoreCase = true)
                                }
                            }
                            else -> null
                        }
                        if (node != null) {
                            provisioned[result.device.address] = Provisioned(
                                name = record.deviceName ?: result.device.name ?: "Mesh 灯",
                                address = result.device.address,
                                rssi = result.rssi,
                                unicast = node.unicastAddress,
                            )
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "mesh identity match failed", e)
                    }
                    return
                }
                val sd = services?.entries
                    ?.firstOrNull { it.key.uuid == PROV_SERVICE }?.value ?: return
                // Some Feasycom modules broadcast an 18-byte payload without the leading
                // 0x00 beacon-type byte; the UUID is only a local identifier, so parse
                // either shape ourselves instead of relying on the library's strict parser.
                val offset = if (sd.size >= 19 && sd[0] == 0.toByte()) 1 else 0
                if (sd.size < offset + 16) return
                try {
                    val buffer = java.nio.ByteBuffer.wrap(sd, offset, 16)
                    val uuid = UUID(buffer.long, buffer.long)
                    val name = record.deviceName ?: result.device.name ?: "Mesh 灯"
                    // A pairing beacon means the lamp dropped its keys, even if we provisioned it
                    // before (reference app: freshBeacons), so it must be provisioned again.
                    found[result.device.address] = Beacon(uuid, name, result.device.address, result.rssi)
                } catch (e: Exception) {
                    Log.w(TAG, "mesh beacon parse failed", e)
                }
            }
        }
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        try {
            delay(timeoutMs)
        } finally {
            scanner.stopScan(callback)
        }
        return MeshScan(
            unprovisioned = found.values.filterNot { it.address in provisioned.keys }.sortedByDescending { it.rssi },
            provisioned = provisioned.values.sortedByDescending { it.rssi },
        )
    }

    // ------------------------------------------------------------- connection

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            Log.i(TAG, "mesh gatt ${g.device.address} status=$status newState=$newState")
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                // 控制命令是逐条 BLE 写，默认 30–50 ms 的连接间隔会把每条命令都拖慢一档；
                // 官方 App 用 20 ms 级别的间隔，这里对齐到高优先级。
                runCatching { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectDeferred?.takeIf { it.isActive }
                    ?.completeExceptionally(BleUnavailableException("mesh 断开 ($status)"))
                if (g === gatt) {
                    // Lamp went away: release the client slot and tell drivers so they can reconnect.
                    runCatching { g.close() }
                    gatt = null
                    dataIn = null
                    _proxyConnected.value = false
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = serviceUuid?.let { g.getService(it) }
            val out = outUuid?.let { service?.getCharacteristic(it) }
            if (service == null || out == null) {
                val pairing = serviceUuid == PROXY_SERVICE && g.getService(PROV_SERVICE) != null
                connectDeferred?.takeIf { it.isActive }?.completeExceptionally(
                    BleUnavailableException(
                        if (pairing) "灯具处于配对模式（已退出本机 Mesh），请在「添加设备 → 南光」重新配网" else "未找到 mesh 服务",
                    ),
                )
                return
            }
            dataIn = inUuid?.let { service.getCharacteristic(it) }
            if (!g.setCharacteristicNotification(out, true)) {
                connectDeferred?.takeIf { it.isActive }?.completeExceptionally(
                    BleUnavailableException("无法订阅 mesh 通知"),
                )
                return
            }
            val ccc = out.getDescriptor(CCC_DESCRIPTOR_UUID)
            if (ccc == null) {
                connectDeferred?.takeIf { it.isActive }?.complete(Unit)
                return
            }
            descriptorDeferred = CompletableDeferred()
            @Suppress("DEPRECATION")
            ccc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            val ok = g.writeDescriptor(ccc)
            if (!ok) {
                connectDeferred?.takeIf { it.isActive }?.completeExceptionally(
                    BleUnavailableException("写入 mesh CCC 失败"),
                )
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            descriptorDeferred?.takeIf { it.isActive }?.complete(status == BluetoothGatt.GATT_SUCCESS)
            if (status != BluetoothGatt.GATT_SUCCESS) {
                connectDeferred?.takeIf { it.isActive }?.completeExceptionally(
                    BleUnavailableException("订阅 mesh 通知失败 ($status)"),
                )
                return
            }
            // MTU only after the CCC write: Android drops a second GATT request while one is pending,
            // and the link counts as ready only once the MTU is settled so no write races it.
            if (!g.requestMtu(247)) connectDeferred?.takeIf { it.isActive }?.complete(Unit)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) this@NordicMeshStack.mtu = mtu
            Log.i(TAG, "mesh mtu=$mtu status=$status")
            if (descriptorDeferred?.isCompleted == true) connectDeferred?.takeIf { it.isActive }?.complete(Unit)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            val pdu = lastWrittenPdu
            if (status == BluetoothGatt.GATT_SUCCESS && pdu != null) {
                // The library's provisioning state machine only advances on write callbacks.
                runCatching { api.handleWriteCallbacks(this@NordicMeshStack.mtu, pdu) }
                    .onFailure { Log.w(TAG, "mesh write callback failed", it) }
            }
            writeDeferred?.takeIf { it.isActive }?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("Pre-API 33 signature")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            enqueueNotification(characteristic.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            enqueueNotification(value)
        }
    }

    private fun enqueueNotification(value: ByteArray) {
        Log.i(TAG, "mesh rx ${value.size}B: " + value.toHex())
        api.handleNotifications(mtu, value)
    }

    private suspend fun connect(device: BluetoothDevice, provisioning: Boolean) {
        // Android often fails the first attempt right away (status 133 / 62) after a link was just
        // closed; one quick retry hides that, a real timeout (lamp off) is not retried.
        for (attempt in 0..1) {
            val started = System.currentTimeMillis()
            try {
                connectOnce(device, provisioning)
                return
            } catch (e: CancellationException) {
                disconnect()
                throw e
            } catch (e: BleUnavailableException) {
                disconnect()
                if (attempt == 1 || System.currentTimeMillis() - started > 3_000) throw e
                Log.i(TAG, "mesh connect dropped early (${e.message}), retrying")
                delay(300)
            }
        }
    }

    private suspend fun connectOnce(device: BluetoothDevice, provisioning: Boolean) {
        disconnect()
        serviceUuid = if (provisioning) PROV_SERVICE else PROXY_SERVICE
        inUuid = if (provisioning) PROV_DATA_IN else PROXY_DATA_IN
        outUuid = if (provisioning) PROV_DATA_OUT else PROXY_DATA_OUT
        mtu = 23
        descriptorDeferred = null
        connectDeferred = CompletableDeferred()
        val g = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            ?: throw BleUnavailableException("connectGatt 失败")
        gatt = g
        withTimeoutOrNull(9_000) { connectDeferred?.await() }
            ?: throw BleUnavailableException("连接灯具超时，请确认灯具已开机且在附近")
    }

    /**
     * Opens the proxy link and sets its filter the way NANLINK and the reference app do:
     * accept list + our provisioner address. The encrypted filter status is also the proof that
     * the lamp still belongs to this network; without it the lamp was re-provisioned elsewhere.
     */
    private suspend fun connectProxy(device: BluetoothDevice) {
        connect(device, provisioning = false)
        val source = network?.selectedProvisioner?.provisionerAddress
            ?: throw BleUnavailableException("mesh 网络未就绪")
        try {
            requestProxyFilter(ProxyConfigSetFilterType(ProxyFilterType(ProxyFilterType.INCLUSION_LIST_FILTER)))
            requestProxyFilter(
                ProxyConfigAddAddressToFilter(listOf(AddressArray((source shr 8).toByte(), source.toByte()))),
            )
        } catch (e: CancellationException) {
            disconnect()
            throw e
        } catch (e: Exception) {
            disconnect()
            throw BleUnavailableException(
                "灯具没有回应本机 Mesh 网络，可能已被南光 App 或其它 App 重新配网。" +
                    "请让灯具进入配对模式，在「添加设备 → 南光」重新配网",
            )
        }
        _proxyConnected.value = true
        Log.i(TAG, "mesh proxy ready ${device.address} src=$source")
    }

    private suspend fun requestProxyFilter(message: MeshMessage) {
        requestConfig(null, message, timeoutMs = 3_000) { it is ProxyConfigFilterStatus }
    }

    // Lights using the shared proxy link; one light disconnecting must not drop the others.
    private val proxyUsers = mutableSetOf<Any>()

    /** Marks [owner] as using the proxy link; call after its connect succeeds. */
    fun acquireProxy(owner: Any) {
        synchronized(proxyUsers) { proxyUsers += owner }
    }

    /** Drops [owner]'s claim and closes the proxy link only when no other light still uses it. */
    fun releaseProxy(owner: Any) {
        val idle = synchronized(proxyUsers) { proxyUsers.remove(owner) && proxyUsers.isEmpty() }
        if (idle) disconnect()
    }

    fun disconnect() {
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
        dataIn = null
        _proxyConnected.value = false
    }

    // ------------------------------------------------------------ provisioning

    suspend fun provision(device: BluetoothDevice, uuid: UUID): ProvisionedMeshNode =
        provisionVendor(device, uuid, VendorProfile.NANLINK)

    suspend fun provisionVendor(
        device: BluetoothDevice,
        uuid: UUID,
        profile: VendorProfile,
    ): ProvisionedMeshNode = setupMutex.withLock {
        val meshNetwork = ensureNetwork()
        // The lamp is advertising as unprovisioned, so any old record of it holds dead keys.
        val bare = uuid.toString().replace("-", "")
        meshNetwork.nodes.filter { it.uuid.replace("-", "").equals(bare, ignoreCase = true) }
            .forEach { stale ->
                Log.i(TAG, "mesh: dropping stale node ${stale.unicastAddress} for re-provisioning")
                forgetBinding(stale.unicastAddress)
                meshNetwork.deleteNode(stale)
            }
        provisionUuid = uuid
        provisionStep = "连接灯具"
        connect(device, provisioning = true)
        val result = CompletableDeferred<ProvisionedMeshNode>()
        provisionDeferred = result
        provisionStep = "发送配网邀请"
        val provisioned = try {
            api.identifyNode(uuid)
            withTimeoutOrNull(90_000) { result.await() }
                ?: throw BleUnavailableException("配网超时（$provisionStep）")
        } finally {
            provisionDeferred = null
            provisionUuid = null
            disconnect()
        }
        // The lamp restarts its GATT service after provisioning; the reference app (and NANLINK)
        // wait 2.6 s before reconnecting to the proxy service on the same device.
        provisionStep = "等待灯具重启蓝牙"
        delay(2_600)
        configureNode(device, provisioned.unicastAddress, meshNetwork, profile)
    }

    @SuppressLint("MissingPermission")
    fun remoteDevice(mac: String): BluetoothDevice {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: throw BleUnavailableException("此设备没有蓝牙")
        return adapter.getRemoteDevice(mac)
    }

    suspend fun configureNanlink(device: BluetoothDevice, unicast: Int): ProvisionedMeshNode =
        setupMutex.withLock { configureNode(device, unicast, ensureNetwork(), VendorProfile.NANLINK) }

    suspend fun configureVendor(
        device: BluetoothDevice,
        unicast: Int,
        profile: VendorProfile,
    ): ProvisionedMeshNode = setupMutex.withLock {
        configureNode(device, unicast, ensureNetwork(), profile)
    }

    suspend fun connectNanlink(device: BluetoothDevice, unicast: Int): String =
        connectVendor(device, unicast, VendorProfile.NANLINK)

    suspend fun connectVendor(device: BluetoothDevice, unicast: Int, profile: VendorProfile): String =
        setupMutex.withLock {
            val meshNetwork = ensureNetwork()
            val node = meshNetwork.nodes.firstOrNull { it.unicastAddress == unicast }
                ?: throw BleUnavailableException("本机 Mesh 缺少该灯具的入网记录")
            if (liveBinding(meshNetwork, unicast) != null || meshNetwork.appKeys.any { it.keyIndex in boundAppKeyIndexes(node, profile) }) {
                // Any live proxy reaches every node of our network (as in the reference app), so a
                // second light or a reconnect after a race does not tear down a working link.
                if (!_proxyConnected.value) connectProxy(device)
            } else {
                configureNode(device, unicast, meshNetwork, profile, keepConnected = true)
            }
            node.uuid
        }

    /** 灯具公布的厂商模型：优先找 company 相同的，找不到就退回 profile 里登记的模型。 */
    private fun candidateModels(node: ProvisionedMeshNode, profile: VendorProfile): List<Int> {
        val vendorModels = node.elements.values
            .flatMap { it.meshModels.keys }
            .filter { (it ushr 16) == profile.companyIdentifier }
        return if (vendorModels.isNotEmpty()) vendorModels.distinct() else listOf(profile.modelIdentifier)
    }

    private fun boundAppKeyIndexes(node: ProvisionedMeshNode, profile: VendorProfile): List<Int> {
        val models = candidateModels(node, profile)
        return node.elements.values
            .flatMap { element -> models.mapNotNull { element.meshModels[it] } }
            .flatMap { it.boundAppKeyIndexes }
            .distinct()
    }

    private fun createAppKey(meshNetwork: MeshNetwork, netKeyIndex: Int): ApplicationKey =
        meshNetwork.createAppKey().apply {
            boundNetKeyIndex = netKeyIndex
            check(meshNetwork.addAppKey(this)) { "无法保存南光 AppKey" }
            Log.i(TAG, "mesh: created local AppKey index=$keyIndex")
        }

    private suspend fun configureNode(
        device: BluetoothDevice,
        unicast: Int,
        meshNetwork: MeshNetwork,
        profile: VendorProfile,
        keepConnected: Boolean = false,
    ): ProvisionedMeshNode {
        val node = meshNetwork.nodes.firstOrNull { it.unicastAddress == unicast }
            ?: throw BleUnavailableException("本机 Mesh 缺少该灯具的入网记录")
        val netKey = meshNetwork.primaryNetworkKey ?: throw BleUnavailableException("Mesh 缺少网络密钥")
        val localKeys = meshNetwork.appKeys.filter { it.boundNetKeyIndex == netKey.keyIndex }
        var appKey = localKeys.firstOrNull { it.keyIndex in boundAppKeyIndexes(node, profile) }
            ?: localKeys.lastOrNull() ?: createAppKey(meshNetwork, netKey.keyIndex)
        var configured = false
        try {
            provisionStep = "连接 Mesh 代理"
            if (!keepConnected || !_proxyConnected.value) connectProxy(device)
            provisionStep = "读取灯具模型"
            val composition = requestConfig(unicast, ConfigCompositionDataGet()) {
                it is ConfigCompositionDataStatus
            } as ConfigCompositionDataStatus
            val models = candidateModels(node, profile)
            val element = composition.elements.values.firstOrNull { e -> models.any { it in e.meshModels } }
                ?: throw BleUnavailableException(
                    "灯具未公布 ${profile.label} 控制模型（company 0x%04X）".format(profile.companyIdentifier),
                )
            val bindable = models.filter { it in element.meshModels }.ifEmpty { listOf(models.first()) }
            Log.i(TAG, "mesh: ${profile.label} dst=$unicast element=${element.elementAddress} models=${bindable.map { "0x%08X".format(it) }}")

            provisionStep = "分发 AppKey"
            suspend fun addKey(key: ApplicationKey) = requestConfig(unicast, ConfigAppKeyAdd(netKey, key)) {
                it is ConfigAppKeyStatus && it.netKeyIndex == netKey.keyIndex && it.appKeyIndex == key.keyIndex
            } as ConfigAppKeyStatus
            var keyStatus = addKey(appKey)
            if (keyStatus.statusCode == KEY_INDEX_ALREADY_STORED) {
                Log.i(TAG, "mesh: lamp already uses AppKey index=${appKey.keyIndex}, trying a new index")
                appKey = createAppKey(meshNetwork, netKey.keyIndex)
                keyStatus = addKey(appKey)
            }
            requireSuccess(keyStatus)
            provisionStep = "绑定灯具模型"
            var bound = false
            var lastError: Exception? = null
            for (model in bindable) {
                try {
                    val status = requestConfig(
                        unicast,
                        ConfigModelAppBind(element.elementAddress, model, appKey.keyIndex),
                    ) {
                        it is ConfigModelAppStatus && it.appKeyIndex == appKey.keyIndex &&
                            it.elementAddress == element.elementAddress && it.modelIdentifier == model
                    } as ConfigModelAppStatus
                    requireSuccess(status)
                    Log.i(TAG, "mesh: ${profile.label} bound model 0x%08X".format(model))
                    bound = true
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "mesh: bind model 0x%08X failed".format(model), e)
                }
            }
            if (!bound) throw lastError ?: BleUnavailableException("模型绑定失败")
            saveBinding(unicast, Binding(element.elementAddress, bindable.first(), appKey.keyIndex))
            Log.i(TAG, "mesh: ${profile.label} ready dst=$unicast element=${element.elementAddress} appKeyIndex=${appKey.keyIndex}")
            provisionStep = "配网完成"
            configured = true
            return node
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "mesh: node $unicast configuration failed at $provisionStep", e)
            throw BleUnavailableException("灯具已入网，$provisionStep 失败：${e.message ?: "未知错误"}。可扫描后继续配置。")
        } finally {
            if (!configured || !keepConnected) disconnect()
        }
    }

    private fun requireSuccess(status: ConfigStatusMessage) {
        if (status.statusCode != 0) {
            throw BleUnavailableException("${status.statusCodeName}（${status.statusCode}）")
        }
    }

    private suspend fun requestConfig(
        source: Int?,
        command: MeshMessage,
        timeoutMs: Long = 6_000,
        accepts: (MeshMessage) -> Boolean,
    ): MeshMessage {
        val request = ConfigRequest(source, accepts)
        configRequest = request
        try {
            // Proxy configuration goes to the proxy itself (unassigned destination).
            api.createMeshPdu(source ?: 0, command)
            return withTimeoutOrNull(timeoutMs) { request.reply.await() }
                ?: throw BleUnavailableException("等待灯具响应超时")
        } finally {
            configRequest = null
        }
    }

    // ------------------------------------------------------------------ vendor

    suspend fun sendVendor(dst: Int, payload: ByteArray, profile: VendorProfile = VendorProfile.NANLINK) {
        if (!_proxyConnected.value) throw BleUnavailableException("灯具蓝牙连接已断开，正在重连")
        val meshNetwork = ensureNetwork()
        liveBinding(meshNetwork, dst)?.let { (b, key) ->
            Log.i(TAG, "${profile.label} vendor dst=${b.element}: ${payload.toHex()}")
            api.createMeshPdu(
                b.element,
                VendorModelMessageUnacked(key, b.model, profile.companyIdentifier, profile.opcode, payload),
            )
            return
        }
        val node = meshNetwork.nodes.firstOrNull { it.unicastAddress == dst }
            ?: throw BleUnavailableException("本机 Mesh 缺少该灯具的入网记录")
        val models = candidateModels(node, profile)
        val element = node.elements.values.firstOrNull { e -> models.any { it in e.meshModels } }
            ?: throw BleUnavailableException("请先完成 ${profile.label} 灯具配置")
        val model = models.firstOrNull { it in element.meshModels } ?: profile.modelIdentifier
        val appKey = meshNetwork.appKeys.firstOrNull { it.keyIndex in boundAppKeyIndexes(node, profile) }
            ?: throw BleUnavailableException("${profile.label} 控制模型尚未绑定 AppKey")
        Log.i(TAG, "${profile.label} vendor dst=${element.elementAddress}: ${payload.toHex()}")
        api.createMeshPdu(
            element.elementAddress,
            VendorModelMessageUnacked(appKey, model, profile.companyIdentifier, profile.opcode, payload),
        )
    }

    private fun enqueueWrite(pdu: ByteArray) {
        writes.trySend(pdu)
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeChunk(pdu: ByteArray) {
        val g = gatt ?: return
        val c = dataIn ?: return
        lastWrittenPdu = pdu
        writeDeferred = CompletableDeferred()
        val noResponse = (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val status = g.writeCharacteristic(
                c,
                pdu,
                if (noResponse) {
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                } else {
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                },
            )
            status == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                c.writeType = if (noResponse) {
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                } else {
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                }
                c.value = pdu
                g.writeCharacteristic(c)
            }
        }
        if (!ok) {
            Log.w(TAG, "mesh write rejected")
            return
        }
        Log.i(TAG, "mesh tx ${pdu.size}B: " + pdu.toHex())
        withTimeoutOrNull(3_000) { writeDeferred?.await() }
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    init {
        api.setMeshManagerCallbacks(managerCallbacks)
        api.setProvisioningStatusCallbacks(provisioningCallbacks)
        api.setMeshStatusCallbacks(statusCallbacks)
        api.loadMeshNetwork()
        scope.launch {
            for (pdu in writes) {
                try {
                    writeChunk(pdu)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "mesh write failed", e)
                }
            }
        }
        scope.launch {
            delay(1_000)
            if (api.meshNetwork == null) {
                Log.i(TAG, "mesh: creating a new network")
                api.createMeshNetwork()
            }
        }
    }

    companion object {
        internal fun encodeBinding(b: Binding): String = "${b.element}:${b.model}:${b.appKeyIndex}"

        internal fun parseBinding(text: String): Binding? =
            text.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }
                ?.let { (element, model, key) -> Binding(element, model, key) }

        /** First unicast above both the phone's address and every node's last element address. */
        internal fun nextFreeUnicast(provisionerAddress: Int?, nodeLastAddresses: List<Int>): Int =
            maxOf(provisionerAddress ?: 0, nodeLastAddresses.maxOrNull() ?: 0) + 1

        /**
         * Source address of the console (ESP32 灯控台) in our network. shortcut: one fixed address, far above
         * what [nextFreeUnicast] hands out, so a second console would collide; allocate per console if that is needed.
         */
        const val CONSOLE_UNICAST = 0x7FF0

        private const val TAG = "LightHub"
        private const val COMPANY_ID = 0x1111
        private const val MODEL_ID = 0x11111111
        private const val VENDOR_OPCODE = 0xC1
        private const val KEY_INDEX_ALREADY_STORED = 0x06

        private val PROV_SERVICE: UUID = UUID.fromString("00001827-0000-1000-8000-00805f9b34fb")
        private val PROV_DATA_IN: UUID = UUID.fromString("00002adb-0000-1000-8000-00805f9b34fb")
        private val PROV_DATA_OUT: UUID = UUID.fromString("00002adc-0000-1000-8000-00805f9b34fb")
        private val PROXY_SERVICE: UUID = UUID.fromString("00001828-0000-1000-8000-00805f9b34fb")
        private val PROXY_DATA_IN: UUID = UUID.fromString("00002add-0000-1000-8000-00805f9b34fb")
        private val PROXY_DATA_OUT: UUID = UUID.fromString("00002ade-0000-1000-8000-00805f9b34fb")
        private val CCC_DESCRIPTOR_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        @Volatile
        private var instance: NordicMeshStack? = null

        fun get(context: Context): NordicMeshStack =
            instance ?: synchronized(this) {
                instance ?: NordicMeshStack(context.applicationContext).also { instance = it }
            }
    }
}
