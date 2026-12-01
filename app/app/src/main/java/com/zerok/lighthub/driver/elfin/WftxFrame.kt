package com.zerok.lighthub.driver.elfin

import java.util.UUID
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 智能精灵 ELFIN（官方 App `com.warpfuture.wfiot`）的 WFTX 手机广播帧，24 字节：
 *
 * ```
 * 0  "WFTX" 57 46 54 58
 * 4  PID 3 字节大端
 * 7  SEQ（每帧 +1）
 * 8  PRODUCT_ID 4 字节
 * 12 TAG 2 字节大端
 * 14 LEN（≤ 8）
 * 15 VALUE
 * .. CHK = (PID 三字节 + TAG 两字节 + LEN + ΣVALUE) & 0xFF，不含 SEQ / PRODUCT_ID
 * .. 随机填充到 24 字节
 * ```
 *
 * 来源：LightLink 6.0.1 `WftxAdvertiser`（作者称已用官方 H5 `BleMeshCodec` 内置真实包逐字节验证），
 * 本项目尚未抓官方 App 空口复核，见 docs/reference-app-lightlink-6.0.1.md。
 *
 * 承载：字节 0..15 作 128 位 Service UUID，16..17 作 16 位 Service Data UUID，18..23 为其内容。
 */
object WftxFrame {
    const val FRAME_SIZE = 24
    private val MAGIC = byteArrayOf(0x57, 0x46, 0x54, 0x58)

    /** LightLink 内置的 PID（`9B7E` 型号）。 */
    const val DEFAULT_PID = 0x2E2A00
    val PRODUCT_ID_9B7E: ByteArray = byteArrayOf(0xDC.toByte(), 0x12, 0x9B.toByte(), 0x7E)

    const val TAG_SWITCH = 0x0001
    const val TAG_SCENE = 0x0004
    const val TAG_BRIGHTNESS = 0x000E
    const val TAG_CCT = 0x000F
    const val TAG_PAIR = 0x00FB
    const val PAIR_VALUE = 0x03

    /** 色温 TAG 的值是 0..100 百分比，按 2800–6500K 线性换算（0 = 最暖）。 */
    const val MIN_KELVIN = 2800
    const val MAX_KELVIN = 6500

    fun encode(
        pid: Int,
        seq: Int,
        tag: Int,
        value: ByteArray,
        productId: ByteArray = PRODUCT_ID_9B7E,
        random: Random = Random.Default,
    ): ByteArray {
        require(value.size <= 8) { "VALUE 最多 8 字节" }
        require(productId.size == 4) { "PRODUCT_ID 必须 4 字节" }
        val out = ByteArray(FRAME_SIZE)
        MAGIC.copyInto(out)
        out[4] = (pid shr 16).toByte()
        out[5] = (pid shr 8).toByte()
        out[6] = pid.toByte()
        out[7] = seq.toByte()
        productId.copyInto(out, 8)
        out[12] = (tag shr 8).toByte()
        out[13] = tag.toByte()
        out[14] = value.size.toByte()
        value.copyInto(out, 15)
        val sum = (4..6).sumOf { out[it].toInt() and 0xFF } +
            (12..14).sumOf { out[it].toInt() and 0xFF } +
            value.sumOf { it.toInt() and 0xFF }
        out[15 + value.size] = sum.toByte()
        for (i in 16 + value.size until FRAME_SIZE) out[i] = random.nextInt(256).toByte()
        return out
    }

    fun power(pid: Int, seq: Int, on: Boolean) = encode(pid, seq, TAG_SWITCH, byteArrayOf(if (on) 1 else 0))

    /** @param percent 1..100（LightLink 下限钳到 1，0 亮度用关灯表达）。 */
    fun brightness(pid: Int, seq: Int, percent: Int) =
        encode(pid, seq, TAG_BRIGHTNESS, byteArrayOf(percent.coerceIn(1, 100).toByte()))

    fun cct(pid: Int, seq: Int, kelvin: Int) = encode(pid, seq, TAG_CCT, byteArrayOf(cctPercent(kelvin).toByte()))

    fun pair(pid: Int, seq: Int) = encode(pid, seq, TAG_PAIR, byteArrayOf(PAIR_VALUE.toByte()))

    fun cctPercent(kelvin: Int): Int =
        ((kelvin.coerceIn(MIN_KELVIN, MAX_KELVIN) - MIN_KELVIN) * 100f / (MAX_KELVIN - MIN_KELVIN)).roundToInt()

    /** 字节 0..15 按大端拼成 UUID，与 LightLink 一致；Android 上空口会按小端写出（待抓包确认官方同样如此）。 */
    fun serviceUuid(frame: ByteArray): UUID = UUID(long(frame, 0), long(frame, 8))

    fun serviceDataUuid(frame: ByteArray): UUID {
        val uuid16 = ((frame[16].toInt() and 0xFF) shl 8) or (frame[17].toInt() and 0xFF)
        return UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(uuid16))
    }

    fun serviceData(frame: ByteArray): ByteArray = frame.copyOfRange(18, FRAME_SIZE)

    fun pidFromHex(text: String): Int? =
        text.trim().takeIf { it.length == 6 }?.toIntOrNull(16)

    fun pidToHex(pid: Int): String = "%06X".format(pid and 0xFFFFFF)

    private fun long(b: ByteArray, from: Int): Long =
        (from until from + 8).fold(0L) { acc, i -> (acc shl 8) or (b[i].toLong() and 0xFF) }
}
