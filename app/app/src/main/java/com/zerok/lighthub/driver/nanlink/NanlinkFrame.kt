package com.zerok.lighthub.driver.nanlink

import com.zerok.lighthub.protocol.ffi.nanlinkUsrCommand

/**
 * NANLINK framing. Reconstructed from com.nanlink.nanlinksdk.nancmd.UsrCommand and
 * com.nanlink.nanbluetooth.feasy.FeasyMessageManger. Encoding lives in the Rust protocol core
 * (protocol/src/nanlink.rs).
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
    fun usrCommand(payload: ByteArray): ByteArray = nanlinkUsrCommand(payload)
}
