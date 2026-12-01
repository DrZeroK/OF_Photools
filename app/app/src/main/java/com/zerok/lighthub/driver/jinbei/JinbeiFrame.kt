package com.zerok.lighthub.driver.jinbei

import com.zerok.lighthub.protocol.ffi.jinbeiBrightness
import com.zerok.lighthub.protocol.ffi.jinbeiCct
import com.zerok.lighthub.protocol.ffi.jinbeiHsi
import com.zerok.lighthub.protocol.ffi.jinbeiMode
import com.zerok.lighthub.protocol.ffi.jinbeiPower
import com.zerok.lighthub.protocol.ffi.jinbeiTint

/**
 * 金贝 Jinbei LED 常亮灯（SIG Mesh，vendor opcode 0x005DCA）。
 *
 * 载荷是 `7E cmd len data... 7E`，`len = data 长度 + 2`。
 *
 * | cmd | 含义 | 数据 |
 * | --- | --- | --- |
 * | 0x01 / 0x03 | 开 / 关 | `1` |
 * | 0x0F | 亮度 | `0..100` |
 * | 0x0B | 色温 | `K/100` |
 * | 0x13 | 绿品红 | `tint+10`（0..20） |
 * | 0x0D | 彩色 | `hue 高, hue 低, 饱和度` |
 * | 0x3D | 模式 | `0` 色温 / `1` 彩色 / `2` 特效 |
 *
 * 编码在 Rust 协议核心（protocol/src/jinbei.rs）。
 */
object JinbeiFrame {
    const val SEND_OPCODE = 0x005DCA
    const val COMPANY = 0x005D
    const val OPCODE_BYTE = 0xCA

    const val MODE_CCT = 0
    const val MODE_HSI = 1

    fun power(on: Boolean): ByteArray = jinbeiPower(on)

    /** @param percent 0..100 */
    fun brightness(percent: Int): ByteArray = jinbeiBrightness(percent)

    fun cct(kelvin: Int): ByteArray = jinbeiCct(kelvin)

    /** @param tint −10..10 */
    fun tint(tint: Int): ByteArray = jinbeiTint(tint)

    fun hsi(hue: Int, saturation: Int): ByteArray = jinbeiHsi(hue, saturation)

    fun mode(mode: Int): ByteArray = jinbeiMode(mode)
}
