package com.zerok.lighthub.driver.sidus

/**
 * Sidus Mesh (amaran) vendor payload for opcode 0x26. Always 10 bytes:
 * byte0 = sum(byte1..9) & 0xFF, byte9 bits0-6 = commandType, bit7 = operaType (1 write / 0 read).
 * Bit offset p lives in byte p/8 at bit p%8. Port of com.sidus.link.libmesh.protocol.*Protocol.
 */
object SidusPayload {
    const val OPCODE = 0x26
    const val FIRMWARE_OPCODE = 0x33

    const val CMD_GET_VER = 0
    const val CMD_HSI = 1
    const val CMD_CCT = 2
    const val CMD_GEL = 3
    const val CMD_RGBW = 4
    const val CMD_XY = 5
    const val CMD_SYSTEM_EFFECT = 7
    const val CMD_FAN_SPEED = 9
    const val CMD_GET_POWER = 10
    const val CMD_SLEEP = 12
    const val CMD_GET_MENU = 14
    const val CMD_BRIGHTNESS = 15
    const val CMD_FACTORY_RESET = 27
    const val CMD_LIGHT_EFFECT_III = 33
    const val CMD_SYSTEM_EFFECT_II = 34
    const val CMD_STAND_BY = 55
    const val CMD_CHECK_FAST_PROVISIONING = 127

    const val EFFECT_OFF = 15

    /** Little-endian bit string of [value] in [width] bits, as BinaryKit.toBinary + reverse does. */
    private fun bits(value: Int, width: Int): String {
        val s = Integer.toBinaryString(value).padStart(width, '0')
        require(s.length == width) { "value $value does not fit in $width bits" }
        return s.reversed()
    }

    fun pack(fields: List<Pair<Int, Int>>): ByteArray {
        val bits = fields.joinToString("") { (v, w) -> bits(v, w) }
        require(bits.length == 80) { "payload must be 80 bits" }
        val out = ByteArray(10)
        for (i in 0 until 10) {
            val chunk = bits.substring(i * 8, i * 8 + 8)
            out[i] = chunk.reversed().toInt(2).toByte()
        }
        out[0] = (out.drop(1).sumOf { it.toInt() and 0xFF } and 0xFF).toByte()
        return out
    }

    private fun tail(cmd: Int, opera: Int = 1) = listOf(cmd to 7, opera to 1)

    fun onOff(on: Boolean) =
        pack(listOf(0 to 8, 0 to 20, 0 to 20, 0 to 8, 0 to 3, 0 to 3, (if (on) 1 else 0) to 2, 8 to 8) + tail(CMD_LIGHT_EFFECT_III))

    fun brightness(intensity: Int, valueMode: Int = 0) =
        pack(listOf(0 to 8, 0 to 20, 0 to 20, 0 to 13, valueMode to 1, intensity to 10) + tail(CMD_BRIGHTNESS))

    fun cct(intensity: Int, kelvin: Int, gm: Int = 100, gmFlag: Int = 0, sleepMode: Int = 1): ByteArray {
        val cctValue = kelvin / 10
        val cctHigh = if (kelvin > 10000) 1 else 0
        val gmHigh: Int
        val gmValue: Int
        if (gmFlag == 0) {
            gmHigh = 0
            gmValue = if (gm > 100) gm / 10 else Math.round(gm / 10f)
        } else {
            gmHigh = if (gm > 100) 1 else 0
            gmValue = if (gmHigh == 1) gm - 100 else gm
        }
        return pack(
            listOf(
                0 to 8, sleepMode to 1, 0 to 20, 0 to 13, cctHigh to 1, gmFlag to 1,
                gmHigh to 1, gmValue to 7, cctValue to 10, intensity to 10,
            ) + tail(CMD_CCT),
        )
    }

    fun hsi(intensity: Int, hue: Int, saturation: Int, kelvin: Int = 5600, gm: Int = 0, gmFlag: Int = 0, sleepMode: Int = 1): ByteArray {
        val cctValue = kelvin / 50
        val cctHigh = if (kelvin > 10000) 1 else 0
        val gmHigh: Int
        val gmValue: Int
        if (gmFlag == 0) {
            gmHigh = 0
            gmValue = Math.round(gm / 10f)
        } else {
            gmHigh = if (gm > 100) 1 else 0
            gmValue = if (gmHigh == 1) gm - 100 else gm
        }
        return pack(
            listOf(
                0 to 8, sleepMode to 1, 0 to 19, cctHigh to 1, gmFlag to 1,
                gmHigh to 1, gmValue to 7, cctValue to 8, saturation to 7, hue to 9, intensity to 10,
            ) + tail(CMD_HSI),
        )
    }

    fun fanSpeed(mode: Int, fixtureSpeed: Int = 0) =
        pack(listOf(0 to 8, 0 to 20, 0 to 20, fixtureSpeed to 16, mode to 8) + tail(CMD_FAN_SPEED))

    fun fanQuery() = pack(listOf(0 to 8, 0 to 20, 0 to 20, 0 to 16, 0 to 8) + tail(CMD_FAN_SPEED, opera = 0))

    fun sleep(mode: Int) = pack(listOf(0 to 8, 0 to 20, 0 to 20, 0 to 16, mode to 8) + tail(CMD_SLEEP))

    fun standby(mode: Int) = pack(listOf(0 to 8, 0 to 20, 0 to 20, 0 to 16, mode to 8) + tail(CMD_STAND_BY))

    fun effectOff() = pack(listOf(0 to 8, 0 to 1, 0 to 20, 0 to 20, 0 to 15, EFFECT_OFF to 8) + tail(CMD_SYSTEM_EFFECT))

    /** Generic read request using the VersionProtocol layout. */
    fun query(cmd: Int) = pack(listOf(0 to 8, 0 to 20, 0 to 20, 0 to 20, 0 to 4, cmd to 7, 0 to 1))

    fun getPower() = pack(listOf(0 to 8, 1 to 24, 0 to 24, 0 to 16, CMD_GET_POWER to 7, 0 to 1))

    fun commandType(params: ByteArray): Int {
        if (params.size < 10) return -1
        return params[9].toInt() and 0x7F
    }

    fun operaType(params: ByteArray): Int {
        if (params.size < 10) return -1
        return (params[9].toInt() shr 7) and 1
    }
}
