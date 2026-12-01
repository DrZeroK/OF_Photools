package com.zerok.lighthub.driver.godox

import com.zerok.lighthub.protocol.ffi.GodoxProductRecord
import com.zerok.lighthub.protocol.ffi.godoxFallback
import com.zerok.lighthub.protocol.ffi.godoxProductByModel
import com.zerok.lighthub.protocol.ffi.godoxProductByRadioId
import com.zerok.lighthub.protocol.ffi.godoxProducts
import com.zerok.lighthub.protocol.ffi.godoxResolveProduct

/**
 * 神牛灯具型号表。
 *
 * 来源：Multi-brand light link 1.0.20（com.pianchang.lighting）assets/godox-protocol.js 的 products 表，
 * 与 Godox Light 4.2.3 的型号枚举一致。radioId 是灯具未入网时广播里带的两位十六进制产品码
 * （GD_LED 的厂商数据 AD 的第 9、8 字节），入网后广播名是 model 字段。
 * 表本身在 Rust 协议核心里（protocol/src/godox.rs，共 218 个型号）。
 */
data class GodoxProduct(
    val radioId: String,
    val model: String,
    val minKelvin: Int,
    val maxKelvin: Int,
    val minTint: Int,
    val maxTint: Int,
    val supportsCct: Boolean,
    val supportsColor: Boolean,
    /** true = 亮度支持 0.1% 小数位（帧里第 7 字节的 decimal 字段）。 */
    val fractionalBrightness: Boolean,
) {
    val supportsTint: Boolean get() = minTint < maxTint
    val supportsBrightnessOnly: Boolean get() = !supportsCct && !supportsColor
}

object GodoxProducts {
    const val UNKNOWN_RADIO_ID = ""

    val all: List<GodoxProduct> by lazy { godoxProducts().map { it.toModel() } }

    /** 型号未知时的兜底：按双色温 COB 处理。 */
    val fallback: GodoxProduct by lazy { godoxFallback().toModel() }

    fun byRadioId(radioId: String?): GodoxProduct? = godoxProductByRadioId(radioId)?.toModel()

    fun byModel(model: String?): GodoxProduct? = godoxProductByModel(model)?.toModel()

    fun resolve(radioId: String?, model: String?): GodoxProduct = godoxResolveProduct(radioId, model).toModel()

    private fun GodoxProductRecord.toModel() = GodoxProduct(
        radioId, model, minKelvin, maxKelvin, minTint, maxTint, supportsCct, supportsColor, fractionalBrightness,
    )
}
