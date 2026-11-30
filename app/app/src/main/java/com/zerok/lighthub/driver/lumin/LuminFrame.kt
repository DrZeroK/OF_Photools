package com.zerok.lighthub.driver.lumin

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
 */
object LuminFrame {
    const val SEND_OPCODE = 0xAE86C0
    const val COMPANY = 0xAE86
    const val OPCODE_BYTE = 0xC0

    private fun packet(vararg body: Int): ByteArray {
        val sum = body.sum()
        val bytes = body.toMutableList()
        bytes += sum and 0xFF
        bytes += (sum shr 8) and 0xFF
        return ByteArray(bytes.size) { bytes[it].toByte() }
    }

    fun power(on: Boolean): ByteArray = packet(0x0D, if (on) 1 else 0)

    fun cct(kelvin: Int, tint: Int): ByteArray =
        packet(0x01, kelvin and 0xFF, (kelvin shr 8) and 0xFF, (tint + 100).coerceIn(0, 200))

    fun hsi(hue: Int, saturation: Int): ByteArray =
        packet(0x02, hue and 0xFF, (hue shr 8) and 0xFF, saturation.coerceIn(0, 100))

    /** @param brightness 0..1000（帧里是 ×10 的刻度） */
    fun brightness(brightness: Int, mode: Int): ByteArray =
        packet(0x00, brightness and 0xFF, (brightness shr 8) and 0xFF, mode)
}
