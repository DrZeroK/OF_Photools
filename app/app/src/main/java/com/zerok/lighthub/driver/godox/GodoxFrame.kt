package com.zerok.lighthub.driver.godox

import com.zerok.lighthub.protocol.ffi.godoxBrightnessPair
import com.zerok.lighthub.protocol.ffi.godoxCct
import com.zerok.lighthub.protocol.ffi.godoxCrc8
import com.zerok.lighthub.protocol.ffi.godoxHsi
import com.zerok.lighthub.protocol.ffi.godoxPower

/**
 * 神牛常亮灯的 Mesh 厂商帧（vendor opcode 0x0211F0，company 0x0211）。
 *
 * 帧长固定 8 字节：`cmd + 6 字节数据 + CRC-8/MAXIM（poly 0x8C，反向）`。
 * 数据排布取自 Multi-brand light link 1.0.20（com.pianchang.lighting）的
 * `assets/godox-protocol.js`，与 Godox Light 4.2.3 的 GodoxCommandApi 一致：
 *
 * - 色温 0xF0：`bri, K/100, (tint+50)&0xFF, 00, tint&0xFF, decimal`
 * - 彩色 0xF1：`bri, hue&0xFF, hue>>8, sat, 00, decimal`
 * - 开关 0xFE：`on?00:01, FF FF FF FF FF`（官方每帧连发两次）
 *
 * bri 是整百分比，decimal 是 0.1% 位（只有 fractionalBrightness 机型写非 0）；
 * tint 是 −100..100 的绿品红偏移，帧里 +50 后按有符号字节写两遍。
 * 编码在 Rust 协议核心（protocol/src/godox.rs）。
 */
object GodoxFrame {
    const val SEND_OPCODE = 0x0211F0
    const val RESPONSE_OPCODE = 0x0211F1

    const val CMD_CCT = 0xF0
    const val CMD_HSI = 0xF1
    const val CMD_POWER = 0xFE

    fun crc8(data: ByteArray): Int = godoxCrc8(data)

    /** 0 = 开，1 = 关。 */
    fun power(on: Boolean): ByteArray = godoxPower(on)

    /**
     * 色温帧。[brightness] 0..100，[decimal] 0..9，[kelvin] 取 100 的倍数（帧内写 K/100），
     * [tint] −100..100。
     */
    fun cct(brightness: Int, decimal: Int, kelvin: Int, tint: Int): ByteArray =
        godoxCct(brightness, decimal, kelvin, tint)

    /** 彩色帧，hue 0..359、saturation 0..100。 */
    fun hsi(brightness: Int, decimal: Int, hue: Int, saturation: Int): ByteArray =
        godoxHsi(brightness, decimal, hue, saturation)

    /** 0..1000 的亮度换成帧里的整百分比 + 0.1% 位。 */
    fun brightnessPair(brightness: Int, fractional: Boolean): Pair<Int, Int> =
        godoxBrightnessPair(brightness, fractional).let { it.first to it.second }
}
