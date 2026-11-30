package com.zerok.lighthub.driver.godox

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
 */
object GodoxFrame {
    const val SEND_OPCODE = 0x0211F0
    const val RESPONSE_OPCODE = 0x0211F1

    const val CMD_CCT = 0xF0
    const val CMD_HSI = 0xF1
    const val CMD_POWER = 0xFE

    private val table = IntArray(256) { init ->
        var c = init
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0x8C else c ushr 1 }
        c
    }

    fun crc8(data: ByteArray): Int {
        var crc = 0
        for (b in data) crc = table[crc xor (b.toInt() and 0xFF)]
        return crc
    }

    private fun frame(vararg data: Int): ByteArray {
        val body = ByteArray(data.size) { data[it].toByte() }
        return body + crc8(body).toByte()
    }

    /** 0 = 开，1 = 关。 */
    fun power(on: Boolean): ByteArray =
        frame(CMD_POWER, if (on) 0x00 else 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF)

    /**
     * 色温帧。[brightness] 0..100，[decimal] 0..9，[kelvin] 取 100 的倍数（帧内写 K/100），
     * [tint] −100..100。
     */
    fun cct(brightness: Int, decimal: Int, kelvin: Int, tint: Int): ByteArray =
        frame(
            CMD_CCT,
            brightness,
            kelvin / 100,
            tint + 50,
            0x00,
            tint,
            decimal,
        )

    /** 彩色帧，hue 0..359、saturation 0..100。 */
    fun hsi(brightness: Int, decimal: Int, hue: Int, saturation: Int): ByteArray =
        frame(
            CMD_HSI,
            brightness,
            hue and 0xFF,
            (hue ushr 8) and 0xFF,
            saturation,
            0x00,
            decimal,
        )

    /** 0..1000 的亮度换成帧里的整百分比 + 0.1% 位。 */
    fun brightnessPair(brightness: Int, fractional: Boolean): Pair<Int, Int> {
        val tenths = if (fractional) brightness else (brightness / 10) * 10
        return (tenths / 10) to (tenths % 10)
    }
}
