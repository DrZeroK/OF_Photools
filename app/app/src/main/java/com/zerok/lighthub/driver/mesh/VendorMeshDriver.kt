package com.zerok.lighthub.driver.mesh

import com.zerok.lighthub.core.driver.BaseLightDriver
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.mesh.MeshTransport
import com.zerok.lighthub.mesh.MeshVendorMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Shared plumbing for SIG Mesh brands: mirrors the transport state and forwards vendor responses. */
abstract class VendorMeshDriver(
    device: LightDevice,
    protected val transport: MeshTransport,
    private val responseOpcode: Int,
) : BaseLightDriver(device) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var listener: Job? = null

    override suspend fun connect() {
        setConnection(ConnectionState.Connecting)
        try {
            val unicast = device.meshAddress
                ?: throw IllegalStateException("${device.name} 缺少 Mesh 地址，请重新配网")
            transport.connect(device.address, unicast)
            listener?.cancel()
            listener = scope.launch {
                launch { transport.incoming.collect { if (it.opcode == responseOpcode) onResponse(it) } }
                launch { transport.connectionState.collect { if (it is ConnectionState.Disconnected) setConnection(it) } }
            }
            setConnection(ConnectionState.Connected)
        } catch (e: Exception) {
            setConnection(ConnectionState.Failed(e.message ?: "Mesh 连接失败"))
        }
    }

    override suspend fun disconnect() {
        listener?.cancel()
        transport.disconnect()
        setConnection(ConnectionState.Disconnected)
    }

    override fun close() {
        scope.cancel()
        transport.close()
    }

    protected open fun onResponse(message: MeshVendorMessage) = Unit

    /** [opcode] 由传输层按品牌固定，这里保留参数只为调用点可读。 */
    protected suspend fun send(opcode: Int, params: ByteArray) {
        val destination = device.meshAddress ?: throw IllegalStateException("${device.name} 缺少 Mesh 地址")
        transport.sendVendor(destination, params)
    }

    protected fun applyPower(on: Boolean) {
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }
}
