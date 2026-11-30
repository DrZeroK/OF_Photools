package com.zerok.lighthub.driver.yongnuo

/**
 * 永诺 Yongnuo 常亮灯（YONGNUO 官方 App）的蓝牙帧。
 *
 * 链路：GATT，写入即用，帧以 `AE` 开头、`56` 结尾（老型号除外）。地址是灯身显示的 CH。
 *
 * | 帧 | 含义 |
 * | --- | --- |
 * | `AE 22 04 56` | 查询（新型号） |
 * | `AE 01 06 CH 00 00 56` | 关 |
 * | `AE 01 06 CH 01 00 56` | 开 |
 * | `AE 03 0A CH Khi Klo bri 00 64 56` | 色温（整百分比） |
 * | `AE 03 09 CH Khi Klo bri A0 frac 56` | 色温（带 0.1% 位） |
 * | `AE 07 09 CH Hhi Hlo sat bri` | 彩色 |
 * | `AE 0F 07 CH corr 56` | 绿品红（tint+10） |
 *
 * 回包 `AE 23 <len> pcHi pcLo ... CH ...`（第 6 字节是通道，第 3、4 字节是产品码）。
 */
object YongnuoFrame {
    const val NAME_TOKEN = "yongnuo"

    fun query(): ByteArray = byteArrayOf(0xAE.toByte(), 0x22, 0x04, 0x56)

    fun power(channel: Int, on: Boolean): ByteArray =
        byteArrayOf(0xAE.toByte(), 0x01, 0x06, channel.toByte(), if (on) 1 else 0, 0x56)

    fun cct(channel: Int, kelvin: Int, percent: Int, tenths: Int, decimal: Boolean): ByteArray {
        val k = kelvin.coerceIn(1000, 20000)
        return if (decimal) {
            byteArrayOf(
                0xAE.toByte(), 0x03, 0x09, channel.toByte(),
                (k shr 8).toByte(), (k and 0xFF).toByte(), percent.toByte(), 0xA0.toByte(), tenths.toByte(), 0x56,
            )
        } else {
            byteArrayOf(
                0xAE.toByte(), 0x03, 0x0A, channel.toByte(),
                (k shr 8).toByte(), (k and 0xFF).toByte(), percent.toByte(), 0x00, 0x64, 0x56,
            )
        }
    }

    fun hsi(channel: Int, hue: Int, saturation: Int, percent: Int): ByteArray =
        byteArrayOf(
            0xAE.toByte(), 0x07, 0x09, channel.toByte(),
            (hue shr 8).toByte(), (hue and 0xFF).toByte(), saturation.toByte(), percent.toByte(),
        )

    /** @param correction 帧里的 tint 修正值，−10..10 偏移后 & 0xFF。 */
    fun tint(channel: Int, correction: Int): ByteArray =
        byteArrayOf(0xAE.toByte(), 0x0F, 0x07, channel.toByte(), correction.toByte(), 0x56)

    /** 解析 `AE 23` 状态回包，取通道与产品码。 */
    fun parseStatus(data: ByteArray): YongnuoStatus? {
        if (data.size < 7) return null
        if (data[0] != 0xAE.toByte() || data[1] != 0x23.toByte()) return null
        val channel = data[6].toInt() and 0xFF
        if (channel == 0) return null
        return YongnuoStatus(
            channel = channel,
            productCode = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF),
        )
    }
}

data class YongnuoStatus(val channel: Int, val productCode: Int)

/** 带 0.1% 亮度的型号（YNPAD100RGB / YNLUX100RGB / YNLUX300RGB / YN150ULTRARGB / YN150ULTRABI）。 */
internal val YONGNUO_DECIMAL_PRODUCTS = setOf(287, 1044, 1051, 1053, 1052)
