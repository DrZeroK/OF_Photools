package com.zerok.lighthub.nikon

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NikonRemoteWireTest {
    @Test fun matchesConsoleHandshakeAndButtonWrites() {
        assertArrayEquals(
            byteArrayOf(1, 0, 0, 0, 0, 0, 0, 0, 1, 4, 3, 2, 1, 8, 7, 6, 5),
            NikonRemoteWire.hello(0x01020304, 0x05060708),
        )
        assertTrue(NikonRemoteWire.accepts(ByteArray(17).apply { this[0] = 2 }, 2))
        assertFalse(NikonRemoteWire.accepts(ByteArray(17).apply { this[0] = 2; this[16] = 1 }, 2))
        assertTrue(NikonRemoteWire.accepts(ByteArray(17).apply { this[0] = 4; this[9] = 1 }, 4))
        assertFalse(NikonRemoteWire.accepts(ByteArray(16).apply { this[0] = 4 }, 4))
        assertArrayEquals(byteArrayOf(2, 2), NikonRemoteWire.button(video = false, pressed = true))
        assertArrayEquals(byteArrayOf(2, 0), NikonRemoteWire.button(video = false, pressed = false))
        assertArrayEquals(byteArrayOf(3, 2), NikonRemoteWire.button(video = true, pressed = true))
        assertArrayEquals(byteArrayOf(3, 0), NikonRemoteWire.button(video = true, pressed = false))
    }
}
