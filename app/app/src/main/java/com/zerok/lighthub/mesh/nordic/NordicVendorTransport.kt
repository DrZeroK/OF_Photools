package com.zerok.lighthub.mesh.nordic

import android.content.Context
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.mesh.MeshTransport
import com.zerok.lighthub.mesh.MeshVendorMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 用本机自建的 Mesh 网络（Nordic provisioner）控制某个厂商模型的灯具。
 *
 * 灯具必须先用 LightHub 配网（`NordicMeshStack.provision`），之后这里负责
 * 连代理、绑定厂商模型、按厂商 opcode 发收 Access 消息。
 */
class NordicVendorTransport(
    context: Context,
    private val profile: NordicMeshStack.VendorProfile,
) : MeshTransport {

    private val stack = NordicMeshStack.get(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _state

    private val _incoming = MutableSharedFlow<MeshVendorMessage>(extraBufferCapacity = 64)
    override val incoming: SharedFlow<MeshVendorMessage> = _incoming

    init {
        scope.launch {
            // A dropped proxy link must not look connected, or commands vanish silently.
            stack.proxyConnected.collect { up ->
                if (!up && _state.value is ConnectionState.Connected) _state.value = ConnectionState.Disconnected
            }
        }
        scope.launch {
            stack.vendorMessages.collect { message ->
                if (message.companyIdentifier == profile.companyIdentifier) {
                    _incoming.emit(
                        MeshVendorMessage(
                            source = message.source,
                            opcode = (message.companyIdentifier shl 8) or (message.opcode and 0xFF),
                            params = message.params,
                        ),
                    )
                }
            }
        }
    }

    override suspend fun connect(proxyAddress: String, proxyUnicast: Int?) {
        val unicast = proxyUnicast
            ?: throw IllegalStateException("${profile.label} 灯具缺少 Mesh 单播地址，请重新配网")
        _state.value = ConnectionState.Connecting
        try {
            stack.connectVendor(stack.remoteDevice(proxyAddress), unicast, profile)
            stack.acquireProxy(this)
            _state.value = ConnectionState.Connected
        } catch (e: Exception) {
            _state.value = ConnectionState.Failed(e.message ?: "Mesh 连接失败")
            throw e
        }
    }

    override suspend fun disconnect() {
        stack.releaseProxy(this)
        _state.value = ConnectionState.Disconnected
    }

    override fun close() = scope.cancel()

    override suspend fun sendVendor(destination: Int, params: ByteArray, ttl: Int) {
        stack.sendVendor(destination, params, profile)
    }
}
