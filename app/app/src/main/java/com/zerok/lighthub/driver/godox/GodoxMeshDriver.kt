package com.zerok.lighthub.driver.godox

import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.driver.mesh.VendorMeshDriver
import com.zerok.lighthub.mesh.MeshCredentialsProvider
import com.zerok.lighthub.mesh.MeshTransport

/**
 * Godox lights over SIG Mesh: vendor opcode 0x0211F0, V2 frames with CRC-8/MAXIM.
 * Only switch / CCT / HSI are ported from GodoxCommandApi; byte scales for brightness
 * and temperature still need a real-fixture check.
 */
class GodoxMeshDriver(
    device: LightDevice,
    transport: MeshTransport,
    credentials: MeshCredentialsProvider,
) : VendorMeshDriver(device, transport, credentials, GodoxFrame.RESPONSE_OPCODE) {

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        val frame = GodoxFrame.power(on)
        send(GodoxFrame.SEND_OPCODE, frame)
        send(GodoxFrame.SEND_OPCODE, frame)
        applyPower(on)
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        throw UnsupportedOperationException("Godox 纯亮度命令尚未核对 (changeBrightnessOffset)")
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        val brightness = state.value.brightness ?: 1000
        // Temperature is a 0..255 index over the fixture range; GM 0..255 with 128 neutral (unverified).
        val span = (device.maxKelvin - device.minKelvin).coerceAtLeast(1)
        val temperature = (kelvin - device.minKelvin) * 255 / span
        send(GodoxFrame.SEND_OPCODE, GodoxFrame.cct(brightness / 4, 0xFF, temperature, greenMagenta * 255 / 200))
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        val brightness = state.value.brightness ?: 1000
        send(GodoxFrame.SEND_OPCODE, GodoxFrame.hsi(brightness / 4, 0xFF, hue, saturation * 255 / 100, 0))
        updateState { it.copy(hue = hue, saturation = saturation) }
    }

    override suspend fun setFan(mode: FanMode) {
        super.setFan(mode)
        throw UnsupportedOperationException("Godox 风扇命令 (changeElectricFanV2) 尚未核对")
    }
}
