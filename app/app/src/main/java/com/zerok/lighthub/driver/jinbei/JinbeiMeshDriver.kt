package com.zerok.lighthub.driver.jinbei

import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.driver.mesh.VendorMeshDriver
import com.zerok.lighthub.mesh.MeshTransport
import kotlinx.coroutines.delay

/** 金贝 Jinbei 常亮灯（SIG Mesh，0x005DCA）。 */
class JinbeiMeshDriver(
    device: LightDevice,
    transport: MeshTransport,
) : VendorMeshDriver(device, transport, 0) {

    private val supportsCct = device.supports(Capability.CCT)
    private val supportsHsi = device.supports(Capability.HSI)

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.power(on))
        applyPower(on)
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.brightness(value / 10))
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        if (supportsHsi) {
            send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.mode(JinbeiFrame.MODE_CCT))
            delay(FRAME_GAP_MS)
        }
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.cct(kelvin))
        delay(FRAME_GAP_MS)
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.tint(greenMagenta - 100))
        delay(FRAME_GAP_MS)
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.brightness((state.value.brightness ?: 1000) / 10))
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta, mode = LightMode.CCT) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.mode(JinbeiFrame.MODE_HSI))
        delay(FRAME_GAP_MS)
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.hsi(hue, saturation))
        delay(FRAME_GAP_MS)
        send(JinbeiFrame.SEND_OPCODE, JinbeiFrame.brightness((state.value.brightness ?: 1000) / 10))
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    private companion object {
        const val FRAME_GAP_MS = 120L
    }
}
