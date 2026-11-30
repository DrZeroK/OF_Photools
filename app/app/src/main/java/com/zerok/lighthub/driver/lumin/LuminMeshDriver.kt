package com.zerok.lighthub.driver.lumin

import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.driver.mesh.VendorMeshDriver
import com.zerok.lighthub.mesh.MeshTransport
import kotlinx.coroutines.delay

/** 印迹 Lumin 常亮灯（SIG Mesh，0xAE86C0）。亮度单独成帧，模式 0/1/2 = 亮度/色温/彩色。 */
class LuminMeshDriver(
    device: LightDevice,
    transport: MeshTransport,
) : VendorMeshDriver(device, transport, 0) {

    private val supportsCct = device.supports(Capability.CCT)
    private val supportsHsi = device.supports(Capability.HSI)

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send(LuminFrame.SEND_OPCODE, LuminFrame.power(on))
        applyPower(on)
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        send(LuminFrame.SEND_OPCODE, LuminFrame.brightness(value, currentMode()))
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        send(LuminFrame.SEND_OPCODE, LuminFrame.cct(kelvin, greenMagenta - 100))
        delay(FRAME_GAP_MS)
        send(LuminFrame.SEND_OPCODE, LuminFrame.brightness(state.value.brightness ?: 1000, 1))
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta, mode = LightMode.CCT) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        send(LuminFrame.SEND_OPCODE, LuminFrame.hsi(hue, saturation))
        delay(FRAME_GAP_MS)
        send(LuminFrame.SEND_OPCODE, LuminFrame.brightness(state.value.brightness ?: 1000, 2))
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    private fun currentMode(): Int = when {
        state.value.mode == LightMode.HSI && supportsHsi -> 2
        supportsCct -> 1
        else -> 0
    }

    private companion object {
        const val FRAME_GAP_MS = 120L
    }
}
