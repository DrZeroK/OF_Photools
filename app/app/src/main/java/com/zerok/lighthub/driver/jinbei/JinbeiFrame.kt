package com.zerok.lighthub.driver.jinbei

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
 */
object JinbeiFrame {
    const val SEND_OPCODE = 0x005DCA
    const val COMPANY = 0x005D
    const val OPCODE_BYTE = 0xCA

    const val MODE_CCT = 0
    const val MODE_HSI = 1

    private fun packet(command: Int, vararg data: Int): ByteArray {
        val bytes = mutableListOf(0x7E, command, data.size + 2)
        bytes += data.toList()
        bytes += 0x7E
        return ByteArray(bytes.size) { bytes[it].toByte() }
    }

    fun power(on: Boolean): ByteArray = if (on) packet(0x01, 1) else packet(0x03, 1)

    /** @param percent 0..100 */
    fun brightness(percent: Int): ByteArray = packet(0x0F, percent.coerceIn(0, 100))

    fun cct(kelvin: Int): ByteArray = packet(0x0B, (kelvin.coerceIn(1000, 20000) / 100))

    /** @param tint −10..10 */
    fun tint(tint: Int): ByteArray = packet(0x13, (tint.coerceIn(-10, 10) + 10))

    fun hsi(hue: Int, saturation: Int): ByteArray =
        packet(0x0D, (hue shr 8) and 0xFF, hue and 0xFF, saturation.coerceIn(0, 100))

    fun mode(mode: Int): ByteArray = packet(0x3D, mode)
}
