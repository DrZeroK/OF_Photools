package com.zerok.lighthub.driver.nanlink

/**
 * NANLINK framing. Reconstructed from com.nanlink.nanlinksdk.nancmd.UsrCommand and
 * com.nanlink.nanbluetooth.feasy.FeasyMessageManger.
 */
object NanlinkFrame {
    // FeasyMesh vendor model: VendorModelMessageUnacked(appKey, 0x11111111, 0x1111, opcode = 0xC1, params)
    const val VENDOR_OPCODE = 0xC1
    const val VENDOR_COMPANY = 0x11111111
    const val VENDOR_MODEL = 0x1111

    // UsrCommand serial wrapper
    const val HEADER_HI = 0xFA
    const val HEADER_LO = 0x55
    const val VERSION = 0x01
    const val TAIL_HI = 0x0D
    const val TAIL_LO = 0x0A

    /** FA 55 | len(2B BE) = payload+9 | 01 | payload | sum16BE(1 + Σ all previous bytes) | 0D 0A */
    fun usrCommand(payload: ByteArray): ByteArray {
        val head = ByteArray(5 + payload.size)
        head[0] = HEADER_HI.toByte()
        head[1] = HEADER_LO.toByte()
        val len = payload.size + 9
        head[2] = (len shr 8).toByte()
        head[3] = len.toByte()
        head[4] = VERSION.toByte()
        payload.copyInto(head, 5)
        var sum = 1
        for (b in head) sum += b.toInt() and 0xFF
        val out = ByteArray(head.size + 4)
        head.copyInto(out)
        out[head.size] = (sum shr 8).toByte()
        out[head.size + 1] = sum.toByte()
        out[head.size + 2] = TAIL_HI.toByte()
        out[head.size + 3] = TAIL_LO.toByte()
        return out
    }
}
