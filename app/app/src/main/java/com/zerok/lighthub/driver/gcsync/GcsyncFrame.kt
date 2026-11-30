package com.zerok.lighthub.driver.gcsync

/**
 * GCSync (INKEE GC series) advertising payload, carried as manufacturer data.
 *
 * FE DA 7E CA | seq | 05 | addr[6] | group | cmd | params[10]   (24 bytes)
 * Reconstructed from GCSync 1.0.5 coblight/sk_remote_controller.dart.
 */
object GcsyncFrame {
    const val MANUFACTURER_ID = 0x004E
    val PREFIX = byteArrayOf(0xFE.toByte(), 0xDA.toByte(), 0x7E, 0xCA.toByte())
    const val VERSION = 0x05

    const val CMD_BOND = 0x10
    const val CMD_UNBOND = 0x11
    const val CMD_ON = 0x41
    const val CMD_OFF = 0x42
    const val CMD_BRIGHTNESS = 0x43
    const val CMD_CCT = 0x46
    const val CMD_HSI = 0x4A
    const val CMD_FX = 0x40
    const val CMD_FX_ALT = 0x60
    const val CMD_TURBO = 0xA1
    const val CMD_FAN = 0xA2
    const val CMD_CHARGE = 0xA4

    const val MIN_KELVIN = 2700
    const val KELVIN_STEP = 38

    fun build(seq: Int, address: ByteArray, group: Int, cmd: Int, params: ByteArray = ByteArray(10)): ByteArray {
        require(address.size == 6) { "address must be 6 bytes" }
        require(params.size <= 10) { "params must be at most 10 bytes" }
        val out = ByteArray(24)
        PREFIX.copyInto(out)
        out[4] = seq.toByte()
        out[5] = VERSION.toByte()
        address.copyInto(out, 6)
        out[12] = group.toByte()
        out[13] = cmd.toByte()
        params.copyInto(out, 14)
        return out
    }

    fun on(seq: Int, address: ByteArray, group: Int) = build(seq, address, group, CMD_ON)
    fun off(seq: Int, address: ByteArray, group: Int) = build(seq, address, group, CMD_OFF)

    /** @param value raw brightness byte as sent by GCSync (0..100). */
    fun brightness(seq: Int, address: ByteArray, group: Int, value: Int) =
        build(seq, address, group, CMD_BRIGHTNESS, byteArrayOf(0, 2, 0, value.toByte(), 0))

    fun cct(seq: Int, address: ByteArray, group: Int, kelvin: Int): ByteArray {
        val step = (kelvin - MIN_KELVIN) / KELVIN_STEP
        require(step in 0..255) { "kelvin out of range" }
        return build(seq, address, group, CMD_CCT, byteArrayOf(0, 2, step.toByte(), 0, 0))
    }

    fun hsi(seq: Int, address: ByteArray, group: Int, hue: Int, saturation: Int, brightness: Int) =
        build(
            seq, address, group, CMD_HSI,
            byteArrayOf((hue shr 8).toByte(), 0x02, hue.toByte(), saturation.toByte(), brightness.toByte()),
        )

    /** Parses "1A2B3C" or "1A:2B:3C" into the 6-byte address field (3 meaningful bytes + zero padding). */
    fun addressFromHex(text: String): ByteArray {
        val clean = text.replace(":", "").replace("-", "")
        require(clean.length == 6) { "address must be 6 hex chars" }
        val out = ByteArray(6)
        for (i in 0 until 3) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
