package com.zerok.lighthub.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ConsoleRelayTest {
    @Test
    fun deviceListRequestMatchesV1WireFrame() {
        assertArrayEquals(
            byteArrayOf(0x4c, 0x48, 1, 2, 7, 0, 0, 0xa9.toByte(), 0xc2.toByte()),
            consoleFrame(type = 2, sequence = 7, payload = byteArrayOf()),
        )
    }
}
