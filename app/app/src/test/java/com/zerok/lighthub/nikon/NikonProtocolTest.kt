package com.zerok.lighthub.nikon

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class NikonProtocolTest {
    @Test
    fun z50iiCaptureAuthenticatesAndReturnsExpectedBytes() {
        // The public nsg Z50 II capture, verified against its documented handshake.
        val hello = hex("01 db e1 13 ec 44 a1 7d 67 01 e5 3a 3c 51 a4 da 3f")
        val challenge = hex("02 29 fa 26 80 5e 3d 94 b9 e4 f2 b3 a8 13 6a d5 16")
        assertArrayEquals(hello, NikonProtocol.stage1(0x677da144ec13e1dbL, 0x3c3ae501, 0x3fdaa451))
        assertArrayEquals(hex("03 db e1 13 ec 44 a1 7d 67 53 ad f1 79 35 8a 83 23"),
            NikonProtocol.stage3(hello, challenge))
        challenge[16] = 0
        assertNull(NikonProtocol.stage3(hello, challenge))
        assertNull(NikonProtocol.stage3(hello, challenge.copyOf(16)))
    }

    @Test
    fun geoCarriesHemispheresNegativeAltitudeAndUtcFixTime() {
        val location = NikonProtocol.geo(-1.5, -179.99999999, -42.0, 8, Instant.parse("2026-12-02T05:06:07.890Z"))
        val expected = hex("7f 00 53 01 1e 00 00 57 b4 00 00 00 08 4d 2a 00 ea 07 0c 02 05 06 07 59 01 57 47 53 2d 38 34")
        assertArrayEquals(expected.copyOf(41), location)
        assertEquals(0x3c3ae501, NikonProtocol.advertisedIdentity(hex("01 e5 3a 3c 00")))
        assertNull(NikonProtocol.advertisedIdentity(hex("01 e5 3a")))
    }

    private fun hex(text: String) = text.split(' ').map { it.toInt(16).toByte() }.toByteArray()
}
