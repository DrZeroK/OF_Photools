package com.zerok.lighthub.driver.yongnuo

import com.zerok.lighthub.protocol.ffi.yongnuoCct
import com.zerok.lighthub.protocol.ffi.yongnuoHsi
import com.zerok.lighthub.protocol.ffi.yongnuoParseStatus
import com.zerok.lighthub.protocol.ffi.yongnuoPower
import com.zerok.lighthub.protocol.ffi.yongnuoQuery
import com.zerok.lighthub.protocol.ffi.yongnuoTint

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
 * 编解码在 Rust 协议核心（protocol/src/yongnuo.rs）。
 */
object YongnuoFrame {
    const val NAME_TOKEN = "yongnuo"

    fun query(): ByteArray = yongnuoQuery()

    fun power(channel: Int, on: Boolean): ByteArray = yongnuoPower(channel, on)

    fun cct(channel: Int, kelvin: Int, percent: Int, tenths: Int, decimal: Boolean): ByteArray =
        yongnuoCct(channel, kelvin, percent, tenths, decimal)

    fun hsi(channel: Int, hue: Int, saturation: Int, percent: Int): ByteArray =
        yongnuoHsi(channel, hue, saturation, percent)

    /** @param correction 帧里的 tint 修正值，−10..10 偏移后 & 0xFF。 */
    fun tint(channel: Int, correction: Int): ByteArray = yongnuoTint(channel, correction)

    /** 解析 `AE 23` 状态回包，取通道与产品码。 */
    fun parseStatus(data: ByteArray): YongnuoStatus? =
        yongnuoParseStatus(data)?.let { YongnuoStatus(channel = it.channel, productCode = it.productCode) }
}

data class YongnuoStatus(val channel: Int, val productCode: Int)

/** 带 0.1% 亮度的型号（YNPAD100RGB / YNLUX100RGB / YNLUX300RGB / YN150ULTRARGB / YN150ULTRABI）。 */
internal val YONGNUO_DECIMAL_PRODUCTS = setOf(287, 1044, 1051, 1053, 1052)
