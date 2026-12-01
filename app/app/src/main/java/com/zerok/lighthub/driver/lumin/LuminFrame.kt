package com.zerok.lighthub.driver.lumin

import com.zerok.lighthub.protocol.ffi.luminBrightness
import com.zerok.lighthub.protocol.ffi.luminCct
import com.zerok.lighthub.protocol.ffi.luminHsi
import com.zerok.lighthub.protocol.ffi.luminPower

/**
 * 印迹 Lumix / Lumin+ 常亮灯（SIG Mesh，vendor opcode 0xAE86C0）。
 *
 * 载荷：`cmd + 数据... + checksum(LE16)`，checksum 是前面所有字节之和（不取低 8 位）。
 *
 * | cmd | 含义 | 数据 |
 * | --- | --- | --- |
 * | 0x0D | 开关 | `1` 开 / `0` 关 |
 * | 0x01 | 色温 | `K 低, K 高, tint+100` |
 * | 0x02 | 彩色 | `hue 低, hue 高, 饱和度` |
 * | 0x00 | 亮度 | `亮度×10 低, 高, 模式`（0 亮度 1 色温 2 彩色） |
 *
 * 编码在 Rust 协议核心（protocol/src/lumin.rs）。
 */
object LuminFrame {
    const val SEND_OPCODE = 0xAE86C0
    const val COMPANY = 0xAE86
    const val OPCODE_BYTE = 0xC0

    fun power(on: Boolean): ByteArray = luminPower(on)

    fun cct(kelvin: Int, tint: Int): ByteArray = luminCct(kelvin, tint)

    fun hsi(hue: Int, saturation: Int): ByteArray = luminHsi(hue, saturation)

    /** @param brightness 0..1000（帧里是 ×10 的刻度） */
    fun brightness(brightness: Int, mode: Int): ByteArray = luminBrightness(brightness, mode)
}
