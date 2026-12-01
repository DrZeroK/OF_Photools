package com.zerok.lighthub.mesh

import com.zerok.lighthub.core.model.ConnectionState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Credentials of one SIG Mesh network, kept for imported vendor networks. */
data class MeshNetworkConfig(
    val netKey: ByteArray,
    val appKey: ByteArray,
    val ivIndex: Long,
    val sequence: Long,
    /** Unicast address the phone uses as source. */
    val sourceAddress: Int,
    val keyIndex: Int = 0,
) {
    init {
        require(netKey.size == 16 && appKey.size == 16) { "mesh keys must be 16 bytes" }
    }
}

/**
 * @param opcode 三字节厂商 opcode，形如 `0x0211F1`（company << 8 | opcode）。
 */
data class MeshVendorMessage(
    val source: Int,
    val opcode: Int,
    val params: ByteArray,
)

/**
 * Transport for SIG Mesh vendor messages: proxy connection (0x1828), AppKey encryption,
 * sequence/IV handling. Brand drivers only build and parse vendor payloads.
 */
interface MeshTransport {
    val connectionState: StateFlow<ConnectionState>
    val incoming: SharedFlow<MeshVendorMessage>

    /** Connects the proxy to [proxyAddress] (BLE MAC) and prepares the node at [proxyUnicast]. */
    suspend fun connect(proxyAddress: String, proxyUnicast: Int?)

    suspend fun disconnect()

    /** Releases the transport for good (its listeners on the shared mesh stack). */
    fun close() = Unit

    /** Sends an AppKey-encrypted access message [params] to [destination] (unicast or group). */
    suspend fun sendVendor(destination: Int, params: ByteArray, ttl: Int = 7)
}

/** Placeholder used before a brand has a working transport. */
class UnavailableMeshTransport(private val reason: String = "SIG Mesh 传输层尚未接入") : MeshTransport {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _state
    override val incoming: SharedFlow<MeshVendorMessage> = kotlinx.coroutines.flow.MutableSharedFlow()

    override suspend fun connect(proxyAddress: String, proxyUnicast: Int?) {
        _state.value = ConnectionState.Failed(reason)
        throw UnsupportedOperationException(reason)
    }

    override suspend fun disconnect() {
        _state.value = ConnectionState.Disconnected
    }

    override suspend fun sendVendor(destination: Int, params: ByteArray, ttl: Int) {
        throw UnsupportedOperationException(reason)
    }
}
