package com.zerok.lighthub.driver.zhiyun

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

    fun crc16(bytes: ByteArray, from: Int, until: Int): Int {
        var remainder = 0
        for (i in from until until) {
            remainder = remainder xor ((bytes[i].toInt() and 0xFF) shl 8)
            repeat(8) {
                remainder = if (remainder and 0x8000 != 0) {
                    ((remainder shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (remainder shl 1) and 0xFFFF
                }
            }
        }
        return remainder and 0xFFFF
    }

    fun encode(sequence: Int, command: Int, payload: ByteArray): ByteArray {
        val bodyLength = MIN_BODY + payload.size
        val bytes = ByteArray(4 + bodyLength + 2)
        bytes[0] = HEADER_0.toByte()
        bytes[1] = HEADER_1.toByte()
        putLe16(bytes, 2, bodyLength)
        putLe16(bytes, 4, TYPE_REQUEST)
        putLe16(bytes, 6, sequence and 0xFFFF)
        putLe16(bytes, 8, command)
        payload.copyInto(bytes, 10)
        putLe16(bytes, bytes.size - 2, crc16(bytes, 4, bytes.size - 2))
        return bytes
    }

    fun queryDeviceInfo(sequence: Int): ByteArray = encode(sequence, CMD_DEVICE_INFO, ByteArray(0))

    fun queryDeviceId(sequence: Int): ByteArray = encode(sequence, CMD_DEVICE_ID, ByteArray(0))

    /** 查询：有效位 0，无值。 */
    fun query(sequence: Int, command: Int, target: Int): ByteArray =
        encode(sequence, command, functionalPayload(command, target, null, null))

    fun brightness(sequence: Int, target: Int, percent: Double): ByteArray =
        encode(sequence, CMD_BRIGHTNESS, functionalPayload(CMD_BRIGHTNESS, target, percent, null))

    fun temperature(sequence: Int, target: Int, kelvin: Int): ByteArray =
        encode(sequence, CMD_TEMPERATURE, functionalPayload(CMD_TEMPERATURE, target, null, kelvin))

    private fun functionalPayload(command: Int, target: Int, percent: Double?, kelvin: Int?): ByteArray {
        val isBrightness = command == CMD_BRIGHTNESS
        val payload = ByteArray(if (isBrightness) 7 else 5)
        putLe16(payload, 0, target)
        if (percent != null || kelvin != null) {
            payload[2] = 1
            if (isBrightness) putFloatLe(payload, 3, percent ?: 0.0) else putLe16(payload, 3, kelvin ?: MIN_KELVIN)
        }
        return payload
    }

    /** 增量解析通知流，返回（剩余字节, 本轮完整帧）。 */
    fun parse(remainder: ByteArray, chunk: ByteArray): Pair<ByteArray, List<Frame>> {
        val bytes = remainder + chunk
        val frames = mutableListOf<Frame>()
        var offset = 0
        while (offset < bytes.size) {
            if (bytes[offset] != HEADER_0.toByte()) {
                offset++
                continue
            }
            if (offset + 1 >= bytes.size) break
            if (bytes[offset + 1] != HEADER_1.toByte()) {
                offset++
                continue
            }
            if (bytes.size - offset < 4) break
            val bodyLength = le16(bytes, offset + 2)
            if (bodyLength < MIN_BODY || bodyLength > MAX_BODY) {
                offset++
                continue
            }
            val bodyEnd = offset + 4 + bodyLength
            if (bytes.size < bodyEnd + 2) break
            if (le16(bytes, bodyEnd) != crc16(bytes, offset + 4, bodyEnd)) {
                offset++
                continue
            }
            frames += Frame(
                type = le16(bytes, offset + 4),
                sequence = le16(bytes, offset + 6),
                command = le16(bytes, offset + 8),
                payload = bytes.copyOfRange(offset + 10, bodyEnd),
            )
            offset = bodyEnd + 2
        }
        return bytes.copyOfRange(minOf(offset, bytes.size), bytes.size) to frames
    }

    fun readDeviceId(frame: Frame?): Int? {
        if (frame == null || frame.type != TYPE_REPLY || frame.command != CMD_DEVICE_ID) return null
        if (frame.payload.size != 2) return null
        return le16(frame.payload, 0)
    }

    /** `0x2003` 回复是 NUL 分隔的 ASCII，里面带 `PL103` / `PL105` 产品码。 */
    fun readDeviceInfo(frame: Frame?): String? {
        if (frame == null || frame.type != TYPE_REPLY || frame.command != CMD_DEVICE_INFO) return null
        val text = frame.payload.map { (it.toInt() and 0xFF).toChar() }.joinToString("")
        return text.split('\u0000')
            .map { it.trim().uppercase() }
            .firstOrNull { it in PRODUCT_CODES }
    }

    fun readBrightness(frame: Frame?, target: Int): Double? {
        if (!matchesRead(frame, CMD_BRIGHTNESS, target, 7)) return null
        val value = floatLe(frame!!.payload, 3)
        return value.takeIf { it.isFinite() && it >= 0.0 && it <= 100.0 }
    }

    fun readTemperature(frame: Frame?, target: Int): Int? {
        if (!matchesRead(frame, CMD_TEMPERATURE, target, 5)) return null
        return le16(frame!!.payload, 3).takeIf { it in MIN_KELVIN..MAX_KELVIN }
    }

    private fun matchesRead(frame: Frame?, command: Int, target: Int, length: Int): Boolean =
        frame != null && frame.type == TYPE_REPLY && frame.command == command &&
            frame.payload.size == length && le16(frame.payload, 0) == target && frame.payload[2] == 0.toByte()

    /** 色温按 100 K 步进对齐，亮度取整并夹到 0..100。 */
    fun normalizeKelvin(kelvin: Int): Int =
        (kotlin.math.round(kelvin.toDouble() / KELVIN_STEP) * KELVIN_STEP)
            .toInt()
            .coerceIn(MIN_KELVIN, MAX_KELVIN)

    fun normalizeBrightness(percent: Int): Int = percent.coerceIn(0, 100)

    val PRODUCT_CODES = setOf("PL103", "PL105")

    fun putLe16(out: ByteArray, offset: Int, value: Int) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    fun le16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    fun putFloatLe(out: ByteArray, offset: Int, value: Double): Unit {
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
