package com.zerok.lighthub.driver.sidus

import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.driver.mesh.VendorMeshDriver
import com.zerok.lighthub.mesh.MeshCredentialsProvider
import com.zerok.lighthub.mesh.MeshTransport
import com.zerok.lighthub.mesh.MeshVendorMessage

/** amaran / Sidus Link lights: vendor opcode 0x26 with 10-byte payloads. */
class SidusMeshDriver(
    device: LightDevice,
    transport: MeshTransport,
    credentials: MeshCredentialsProvider,
) : VendorMeshDriver(device, transport, credentials, SidusPayload.OPCODE) {

    override fun onResponse(message: MeshVendorMessage) {
        val params = message.params
        if (message.source != device.meshAddress || SidusPayload.operaType(params) != 0) return
        when (SidusPayload.commandType(params)) {
            SidusPayload.CMD_CCT -> parseCct(params)
            SidusPayload.CMD_HSI -> parseHsi(params)
        }
    }

    private fun field(params: ByteArray, offset: Int, width: Int): Int {
        var value = 0
        for (i in 0 until width) {
            val bit = (params[(offset + i) / 8].toInt() shr ((offset + i) % 8)) and 1
            value = value or (bit shl i)
        }
        return value
    }

    private fun parseCct(p: ByteArray) = updateState {
        it.copy(brightness = field(p, 62, 10), kelvin = field(p, 52, 10) * 10)
    }

    private fun parseHsi(p: ByteArray) = updateState {
        it.copy(brightness = field(p, 62, 10), hue = field(p, 53, 9), saturation = field(p, 46, 7))
    }

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        send(SidusPayload.OPCODE, SidusPayload.onOff(on))
        applyPower(on)
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        send(SidusPayload.OPCODE, SidusPayload.brightness(value))
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        val brightness = state.value.brightness ?: 1000
        send(SidusPayload.OPCODE, SidusPayload.cct(brightness, kelvin, greenMagenta))
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        val brightness = state.value.brightness ?: 1000
        val kelvin = state.value.kelvin ?: 5600
        send(SidusPayload.OPCODE, SidusPayload.hsi(brightness, hue, saturation, kelvin))
        updateState { it.copy(hue = hue, saturation = saturation) }
    }

    override suspend fun setFan(mode: FanMode) {
        super.setFan(mode)
        // FanMode ordinals match Sidus codes: MANUAL 0, SMART 1, MAX 2, OFF 3, HIGH 4, MEDIUM 5, LOW 6, SILENT 7.
        send(SidusPayload.OPCODE, SidusPayload.fanSpeed(mode.ordinal))
        updateState { it.copy(fanMode = mode) }
    }

    override suspend fun refresh() {
        send(SidusPayload.OPCODE, SidusPayload.query(SidusPayload.CMD_GET_VER))
    }
}
