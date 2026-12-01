package com.zerok.lighthub.driver.zhiyun

import com.zerok.lighthub.protocol.ffi.ZhiyunFrameRecord
import com.zerok.lighthub.protocol.ffi.zhiyunBrightness
import com.zerok.lighthub.protocol.ffi.zhiyunCrc16
import com.zerok.lighthub.protocol.ffi.zhiyunEncode
import com.zerok.lighthub.protocol.ffi.zhiyunNormalizeBrightness
import com.zerok.lighthub.protocol.ffi.zhiyunNormalizeKelvin
import com.zerok.lighthub.protocol.ffi.zhiyunParse
import com.zerok.lighthub.protocol.ffi.zhiyunQuery
import com.zerok.lighthub.protocol.ffi.zhiyunQueryDeviceId
import com.zerok.lighthub.protocol.ffi.zhiyunQueryDeviceInfo
import com.zerok.lighthub.protocol.ffi.zhiyunReadBrightness
import com.zerok.lighthub.protocol.ffi.zhiyunReadDeviceId
import com.zerok.lighthub.protocol.ffi.zhiyunReadDeviceInfo
import com.zerok.lighthub.protocol.ffi.zhiyunReadTemperature
import com.zerok.lighthub.protocol.ffi.zhiyunTemperature

/**
 * 智云 Zhiyun ZYLink 控制帧（参考 ZY Vega 1.1.7 的 `ZYLightControllPacket`）。
 *
 * 链路：GATT，Service `0000FEE9`，写 `d44bc439-…-129600`，通知 `d44bc439-…-129601`，20 字节包。
 *
 * 帧：`24 3C | bodyLen(LE16) | type(LE16) | seq(LE16) | cmd(LE16) | payload | crc(LE16)`
 * - `bodyLen = 6 + payload.size`
 * - `type`：请求 `0x0100`，回复 `0x0001`
 * - `crc`：CRC-16/CCITT（poly 0x1021，初值 0），覆盖从 `type` 到 payload 末尾
 *
 * payload 前缀固定 `target(LE16) + 有效位`：查询时有效位 0 且无值；设置时有效位 1，后面跟值
 * （亮度 float32 LE 百分比，色温 uint16 LE 开尔文）。
 *
 * 编解码在 Rust 协议核心（protocol/src/zhiyun.rs）；这里只留原地改数组的字节小工具。
 */
object ZhiyunFrame {
    const val HEADER_0 = 0x24
    const val HEADER_1 = 0x3C
    const val TYPE_REQUEST = 0x0100
    const val TYPE_REPLY = 0x0001

    const val CMD_BRIGHTNESS = 0x1001
    const val CMD_TEMPERATURE = 0x1002
    const val CMD_DEVICE_INFO = 0x2003
    const val CMD_DEVICE_ID = 0x2005

    const val MIN_KELVIN = 2700
    const val MAX_KELVIN = 6500
    const val KELVIN_STEP = 100

    /** MOLUS X100 不走 ZYLink 分配器，地址固定 0x8003。 */
    const val FALLBACK_TARGET_X100 = 0x8003

    const val MIN_BODY = 6
    const val MAX_BODY = 1024

    data class Frame(val type: Int, val sequence: Int, val command: Int, val payload: ByteArray)

    fun crc16(bytes: ByteArray, from: Int, until: Int): Int = zhiyunCrc16(bytes.copyOfRange(from, until))

    fun encode(sequence: Int, command: Int, payload: ByteArray): ByteArray = zhiyunEncode(sequence, command, payload)

    fun queryDeviceInfo(sequence: Int): ByteArray = zhiyunQueryDeviceInfo(sequence)

    fun queryDeviceId(sequence: Int): ByteArray = zhiyunQueryDeviceId(sequence)

    /** 查询：有效位 0，无值。 */
    fun query(sequence: Int, command: Int, target: Int): ByteArray = zhiyunQuery(sequence, command, target)

    fun brightness(sequence: Int, target: Int, percent: Double): ByteArray = zhiyunBrightness(sequence, target, percent)

    fun temperature(sequence: Int, target: Int, kelvin: Int): ByteArray = zhiyunTemperature(sequence, target, kelvin)

    /** 增量解析通知流，返回（剩余字节, 本轮完整帧）。 */
    fun parse(remainder: ByteArray, chunk: ByteArray): Pair<ByteArray, List<Frame>> =
        zhiyunParse(remainder, chunk).let { result ->
            result.rest to result.frames.map { Frame(it.frameType, it.sequence, it.command, it.payload) }
        }

    fun readDeviceId(frame: Frame?): Int? = frame?.let { zhiyunReadDeviceId(it.toFfi()) }

    /** `0x2003` 回复是 NUL 分隔的 ASCII，里面带 `PL103` / `PL105` 产品码。 */
    fun readDeviceInfo(frame: Frame?): String? = frame?.let { zhiyunReadDeviceInfo(it.toFfi()) }

    fun readBrightness(frame: Frame?, target: Int): Double? = frame?.let { zhiyunReadBrightness(it.toFfi(), target) }

    fun readTemperature(frame: Frame?, target: Int): Int? = frame?.let { zhiyunReadTemperature(it.toFfi(), target) }

    /** 色温按 100 K 步进对齐，亮度取整并夹到 0..100。 */
    fun normalizeKelvin(kelvin: Int): Int = zhiyunNormalizeKelvin(kelvin)

    fun normalizeBrightness(percent: Int): Int = zhiyunNormalizeBrightness(percent)

    val PRODUCT_CODES = setOf("PL103", "PL105")

    private fun Frame.toFfi() = ZhiyunFrameRecord(type, sequence, command, payload)

    // In-place byte helpers: they write into the caller's array, which a call across FFI cannot do.
    fun putLe16(out: ByteArray, offset: Int, value: Int) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    fun le16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    fun putFloatLe(out: ByteArray, offset: Int, value: Double) {
        val bits = java.lang.Float.floatToIntBits(value.toFloat())
        out[offset] = (bits and 0xFF).toByte()
        out[offset + 1] = ((bits shr 8) and 0xFF).toByte()
        out[offset + 2] = ((bits shr 16) and 0xFF).toByte()
        out[offset + 3] = ((bits shr 24) and 0xFF).toByte()
    }

    fun floatLe(bytes: ByteArray, offset: Int): Double {
        val bits = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        return java.lang.Float.intBitsToFloat(bits).toDouble()
    }
}
