package com.zerok.lighthub.driver.nanlink

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class NanlinkFrameTest {
    private fun hex(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun usrCommandWrapsPayload() {
        // FA 55 | len = payload+9 | 01 | payload | 1 + sum(previous) | 0D 0A
        val frame = NanlinkFrame.usrCommand(hex(0x01, 0x02))
        assertArrayEquals(hex(0xFA, 0x55, 0x00, 0x0B, 0x01, 0x01, 0x02, 0x01, 0x5F, 0x0D, 0x0A), frame)
    }

    @Test
    fun lengthFieldCoversWholeFrame() {
        val payload = ByteArray(20) { it.toByte() }
        val frame = NanlinkFrame.usrCommand(payload)
        assertArrayEquals(payload, frame.copyOfRange(5, 25))
        val len = ((frame[2].toInt() and 0xFF) shl 8) or (frame[3].toInt() and 0xFF)
        org.junit.Assert.assertEquals(frame.size, len)
    }
}
