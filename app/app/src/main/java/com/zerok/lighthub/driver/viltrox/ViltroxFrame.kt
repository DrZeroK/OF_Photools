package com.zerok.lighthub.driver.viltrox

import com.zerok.lighthub.protocol.ffi.viltroxControl

/**
 * 唯卓仕 Viltrox 常亮灯（SIG Mesh，vendor opcode `company<<8 | 0xC0`，出厂 company `0x0002`）。
 *
 * 载荷固定 4 字节：`(开灯?0x80:0)|亮度, tint+100, K/100, 00`。
 * 直连 GATT（NUS `6e400002`）写的是同一组 4 字节。编码在 Rust 协议核心（protocol/src/viltrox.rs）。
 */
object ViltroxFrame {
    const val COMPANY = 0x0002
    const val OPCODE_BYTE = 0xC0
    const val SEND_OPCODE = 0x0002C0

    fun control(on: Boolean, brightnessPercent: Int, kelvin: Int, tint: Int): ByteArray =
        viltroxControl(on, brightnessPercent, kelvin, tint)
}
