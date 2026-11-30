package com.zerok.lighthub.driver.viltrox

import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.driver.mesh.VendorMeshDriver
import com.zerok.lighthub.mesh.MeshTransport

/** 唯卓仕 Viltrox 常亮灯（SIG Mesh，0x0002C0）。整帧即完整状态，不需要分步下发。 */
class ViltroxMeshDriver(
    device: LightDevice,
    transport: MeshTransport,
) : VendorMeshDriver(device, transport, 0) {

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        push(on = on)
        updateState { it.copy(power = if (on) PowerState.ON else PowerState.OFF) }
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        push(brightness = value)
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        push(kelvin = kelvin, greenMagenta = greenMagenta)
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta, mode = LightMode.CCT) }
    }

    private suspend fun push(
        on: Boolean = state.value.power != PowerState.OFF,
        brightness: Int = state.value.brightness ?: 1000,
        kelvin: Int = state.value.kelvin ?: 5600,
        greenMagenta: Int = state.value.greenMagenta ?: 100,
    ) {
        send(
            ViltroxFrame.SEND_OPCODE,
            ViltroxFrame.control(on, brightness / 10, kelvin, greenMagenta - 100),
        )
    }
}
