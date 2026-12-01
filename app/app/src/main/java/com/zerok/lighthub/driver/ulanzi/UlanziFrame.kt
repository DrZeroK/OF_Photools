package com.zerok.lighthub.driver.ulanzi

import com.zerok.lighthub.protocol.ffi.ulanziBrightness
import com.zerok.lighthub.protocol.ffi.ulanziCct
import com.zerok.lighthub.protocol.ffi.ulanziFrame
import com.zerok.lighthub.protocol.ffi.ulanziHsi
import com.zerok.lighthub.protocol.ffi.ulanziMode
import com.zerok.lighthub.protocol.ffi.ulanziModeOf
import com.zerok.lighthub.protocol.ffi.ulanziParseStatus
import com.zerok.lighthub.protocol.ffi.ulanziPower
import com.zerok.lighthub.protocol.ffi.ulanziQuery
import com.zerok.lighthub.protocol.ffi.ulanziTint

/**
 * 优篮子 Ulanzi（Creator 3.0.4）的蓝牙帧。
 *
 * 链路：GATT，Service `FFF0`，写 `FFF2`，通知 `FFF1`，20 字节包。
 * 帧：`FF opcode len payload... sum  AA`（sum = payload 逐字节求和 & 0xFF）。
 *
 * | opcode | 含义 | 载荷 |
 * | --- | --- | --- |
 * | A1 | 设置 | `00` 开 / `01` 关 / `02` 色温模式 / `03` 彩色模式 / 特效码 |
 * | A2 | 亮度 | `0..100` |
 * | A3 | 色温 | 大端 2 字节，K |
 * | A4 | 彩色 | hue 大端 2 字节 + 饱和度 |
 * | A5 | 绿品红 | `tint+10`（0..20） |
 *
 * 编解码在 Rust 协议核心（protocol/src/ulanzi.rs）。
 */
object UlanziFrame {
    const val NAME_TOKEN = "ulanzi"

    const val SETTINGS = 0xA1
    const val BRIGHTNESS = 0xA2
    const val CCT = 0xA3
    const val HSI = 0xA4
    const val TINT = 0xA5

    const val MODE_CCT = 0x02
    const val MODE_HSI = 0x03
    const val POWER_ON = 0x00
    const val POWER_OFF = 0x01

    fun frame(opcode: Int, vararg payload: Int): ByteArray = ulanziFrame(opcode, payload.toList())

    /** 连上后先问一次状态：`FF A1 01 30 30 AA`。 */
    fun query(): ByteArray = ulanziQuery()

    fun power(on: Boolean): ByteArray = ulanziPower(on)

    fun mode(mode: Int): ByteArray = ulanziMode(mode)

    /** @param percent 0..100 */
    fun brightness(percent: Int): ByteArray = ulanziBrightness(percent)

    fun cct(kelvin: Int): ByteArray = ulanziCct(kelvin)

    fun hsi(hue: Int, saturation: Int): ByteArray = ulanziHsi(hue, saturation)

    /** @param tint −10..10 */
    fun tint(tint: Int): ByteArray = ulanziTint(tint)

    /** 状态回包（`FF B1 <总长 19> ...`），解析失败返回 null。 */
    fun parseStatus(data: ByteArray): UlanziStatus? = ulanziParseStatus(data)?.let {
        UlanziStatus(
            power = it.power,
            brightness = it.brightness,
            kelvin = it.kelvin,
            hue = it.hue,
            saturation = it.saturation,
            effectCode = it.effectCode,
            supportsTint = it.supportsTint,
            tint = it.tint,
            minKelvin = it.minKelvin,
            maxKelvin = it.maxKelvin,
            brightnessMax = it.brightnessMax,
        )
    }
}

data class UlanziStatus(
    val power: Boolean,
    val brightness: Int?,
    val kelvin: Int?,
    val hue: Int?,
    val saturation: Int?,
    val effectCode: Int,
    val supportsTint: Boolean,
    val tint: Int?,
    val minKelvin: Int?,
    val maxKelvin: Int?,
    val brightnessMax: Int?,
) {
    /** 状态里的特效码 2/3 分别代表色温与彩色模式。 */
    val mode: Int? get() = ulanziModeOf(effectCode)
}
