package com.zerok.lighthub.driver.godox

/**
 * Godox Light mesh frames (vendor opcode 0x0211F0, response 0x0211F1).
 * V2: model + 5 data + end + CRC-8/MAXIM   (8 bytes)
 * V3: cmd + (len+3) + data + CRC-8/MAXIM
 * Port of com.godox.agm.GodoxCommandApi / ble.mesh.util.CRC8Util.
 */
object GodoxFrame {
    const val SEND_OPCODE = 0x0211F0
    const val RESPONSE_OPCODE = 0x0211F1

    const val MODEL_SWITCH = 254
    const val MODEL_CCT = 240
    const val MODEL_HSI = 241
    const val END_DEFAULT = 255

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

    fun v2(model: Int, end: Int, data: ByteArray): ByteArray {
        require(data.size in 1..5) { "V2 carries 1..5 data bytes" }
        val body = ByteArray(7)
        body[0] = model.toByte()
        body.fill(0xFF.toByte(), 1)
        data.copyInto(body, 1)
        body[6] = end.toByte()
        return body + crc8(body).toByte()
    }

    fun v3(cmd: Int, data: ByteArray): ByteArray {
        val body = ByteArray(data.size + 2)
        body[0] = cmd.toByte()
        body[1] = (data.size + 3).toByte()
        data.copyInto(body, 2)
        return body + crc8(body).toByte()
    }

    /** Godox sends the switch frame twice. 0 = on, 1 = off. */
    fun power(on: Boolean) = v2(MODEL_SWITCH, END_DEFAULT, byteArrayOf(if (on) 0 else 1))

    fun cct(brightness: Int, brightnessPoint: Int, temperature: Int, gm: Int, circle: Int = -1, gm2: Int = -1) =
        v2(MODEL_CCT, brightnessPoint, bytes(brightness, temperature, gm, circle, gm2))

    fun hsi(brightness: Int, brightnessPoint: Int, hue: Int, saturation: Int, mode: Int) =
        v2(MODEL_HSI, brightnessPoint, bytes(brightness, hue and 0xFF, hue shr 8, saturation, mode))

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
