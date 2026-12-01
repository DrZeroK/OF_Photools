package com.zerok.lighthub.driver.elfin

import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.protocol.ffi.wftxCctPercent
import com.zerok.lighthub.protocol.ffi.wftxEncode
import com.zerok.lighthub.protocol.ffi.wftxPidFromHex
import com.zerok.lighthub.protocol.ffi.wftxPidToHex
import java.util.UUID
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
 * 编码在 Rust 协议核心（protocol/src/wftx.rs）；随机填充由这里的 [Random] 生成后传入。
 */
object WftxFrame {
    const val FRAME_SIZE = 24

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
        // Same draws in the same order as before: one nextInt(256) per padding byte, none for an invalid VALUE.
        val padding = ByteArray(if (value.size <= 8) FRAME_SIZE - 16 - value.size else 0) { random.nextInt(256).toByte() }
        return rust { wftxEncode(pid, seq, tag, value, productId, padding) }
    }

    fun power(pid: Int, seq: Int, on: Boolean) = encode(pid, seq, TAG_SWITCH, byteArrayOf(if (on) 1 else 0))

    /** @param percent 1..100（LightLink 下限钳到 1，0 亮度用关灯表达）。 */
    fun brightness(pid: Int, seq: Int, percent: Int) =
        encode(pid, seq, TAG_BRIGHTNESS, byteArrayOf(percent.coerceIn(1, 100).toByte()))

    fun cct(pid: Int, seq: Int, kelvin: Int) = encode(pid, seq, TAG_CCT, byteArrayOf(cctPercent(kelvin).toByte()))

    fun pair(pid: Int, seq: Int) = encode(pid, seq, TAG_PAIR, byteArrayOf(PAIR_VALUE.toByte()))

    fun cctPercent(kelvin: Int): Int = wftxCctPercent(kelvin)

    /** 字节 0..15 按大端拼成 UUID，与 LightLink 一致；Android 上空口会按小端写出（待抓包确认官方同样如此）。 */
    fun serviceUuid(frame: ByteArray): UUID = UUID(long(frame, 0), long(frame, 8))

    fun serviceDataUuid(frame: ByteArray): UUID {
        val uuid16 = ((frame[16].toInt() and 0xFF) shl 8) or (frame[17].toInt() and 0xFF)
        return UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(uuid16))
    }

    fun serviceData(frame: ByteArray): ByteArray = frame.copyOfRange(18, FRAME_SIZE)

    fun pidFromHex(text: String): Int? = wftxPidFromHex(text)

    fun pidToHex(pid: Int): String = wftxPidToHex(pid)

    private fun long(b: ByteArray, from: Int): Long =
        (from until from + 8).fold(0L) { acc, i -> (acc shl 8) or (b[i].toLong() and 0xFF) }
}
