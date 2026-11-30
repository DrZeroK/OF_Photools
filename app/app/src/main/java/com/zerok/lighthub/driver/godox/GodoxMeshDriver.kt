package com.zerok.lighthub.driver.godox

import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.driver.mesh.VendorMeshDriver
import com.zerok.lighthub.mesh.MeshTransport

/**
 * 神牛常亮灯（SIG Mesh，vendor opcode 0x0211F0）。
 *
 * 帧格式与型号能力表都按 Multi-brand light link 1.0.20 的 godox-protocol.js 实现：
 * 亮度不单独成帧，而是跟着色温/彩色帧下发；型号（双色温 / 彩色 / 带小数亮度）
 * 决定用哪个帧、以及色温和 tint 的取值范围。
 */
class GodoxMeshDriver(
    device: LightDevice,
    transport: MeshTransport,
): VendorMeshDriver(device, transport, GodoxFrame.RESPONSE_OPCODE) {

    private val product: GodoxProduct = GodoxProducts.byModel(device.name) ?: GodoxProducts.fallback

    override suspend fun setPower(on: Boolean) {
        super.setPower(on)
        val frame = GodoxFrame.power(on)
        send(GodoxFrame.SEND_OPCODE, frame)
        send(GodoxFrame.SEND_OPCODE, frame)
        applyPower(on)
    }

    override suspend fun setBrightness(value: Int) {
        super.setBrightness(value)
        sendParameters(brightness = value)
        updateState { it.copy(brightness = value) }
    }

    override suspend fun setCct(kelvin: Int, greenMagenta: Int) {
        super.setCct(kelvin, greenMagenta)
        val tint = (greenMagenta - 100).coerceIn(product.minTint, product.maxTint)
        sendParameters(kelvin = kelvin, tint = tint)
        updateState { it.copy(kelvin = kelvin, greenMagenta = greenMagenta, mode = LightMode.CCT) }
    }

    override suspend fun setHsi(hue: Int, saturation: Int) {
        super.setHsi(hue, saturation)
        sendParameters(hue = hue, saturation = saturation)
        updateState { it.copy(hue = hue, saturation = saturation, mode = LightMode.HSI) }
    }

    override suspend fun setFan(mode: FanMode) {
        super.setFan(mode)
        // 参考实现里神牛只用 0xF0 / 0xF1 / 0xFE 三条命令，常亮灯的厂商帧里没有风扇。
        throw UnsupportedOperationException("神牛常亮灯的 Mesh 帧没有风扇命令")
    }

    private suspend fun sendParameters(
        brightness: Int = state.value.brightness ?: 1000,
        kelvin: Int? = null,
        tint: Int? = null,
        hue: Int? = null,
        saturation: Int? = null,
    ) {
        val (bri, decimal) = GodoxFrame.brightnessPair(brightness, product.fractionalBrightness)
        val current = state.value
        val hsiMode = product.supportsColor && (current.mode == LightMode.HSI || !product.supportsCct)
        val frame = if (hsiMode) {
            GodoxFrame.hsi(
                brightness = bri,
                decimal = decimal,
                hue = hue ?: current.hue ?: 0,
                saturation = saturation ?: current.saturation ?: 0,
            )
        } else {
            val target = (kelvin ?: current.kelvin ?: product.maxKelvin)
                .coerceIn(product.minKelvin, product.maxKelvin)
            val offset = (tint ?: ((current.greenMagenta ?: 100) - 100))
                .coerceIn(product.minTint, product.maxTint)
            GodoxFrame.cct(
                brightness = bri,
                decimal = decimal,
                kelvin = (target / 100) * 100,
                tint = offset,
            )
        }
        send(GodoxFrame.SEND_OPCODE, frame)
    }
}
