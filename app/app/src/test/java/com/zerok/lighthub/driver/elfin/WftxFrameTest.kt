package com.zerok.lighthub.driver.elfin

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 向量按 LightLink 6.0.1 `WftxAdvertiser.buildFrame` 手算（PID 2E2A00、PRODUCT_ID DC129B7E），
 * 只比对确定部分（前 15+LEN+1 字节），随机填充不比。尚未与官方 App 空口抓包对过。
 */
class WftxFrameTest {
    private val pid = WftxFrame.DEFAULT_PID

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun assertPrefix(expected: String, frame: ByteArray) {
        assertEquals(WftxFrame.FRAME_SIZE, frame.size)
        val want = hex(expected)
        assertArrayEquals(want, frame.copyOf(want.size))
    }

    @Test
    fun goldenFrames() {
        assertPrefix("574654582E2A0000DC129B7E0001" + "01" + "01" + "5B", WftxFrame.power(pid, 0, true))
        assertPrefix("574654582E2A0000DC129B7E000E" + "01" + "32" + "99", WftxFrame.brightness(pid, 0, 50))
        assertPrefix("574654582E2A0000DC129B7E000F" + "01" + "00" + "68", WftxFrame.cct(pid, 0, 2800))
        assertPrefix("574654582E2A0000DC129B7E00FB" + "01" + "03" + "57", WftxFrame.pair(pid, 0))
    }

    @Test
    fun seqIsNotInChecksum() {
        val a = WftxFrame.power(pid, 0, true)
        val b = WftxFrame.power(pid, 0x7F, true)
        assertEquals(0x7F, b[7].toInt())
        assertEquals(a[16], b[16])
    }

    @Test
    fun cctPercentMapsRange() {
        assertEquals(0, WftxFrame.cctPercent(2000))
        assertEquals(0, WftxFrame.cctPercent(2800))
        assertEquals(50, WftxFrame.cctPercent(4650))
        assertEquals(100, WftxFrame.cctPercent(6500))
        assertEquals(100, WftxFrame.cctPercent(9000))
    }

    @Test
    fun brightnessClampsToOne() {
        assertEquals(1, WftxFrame.brightness(pid, 0, 0)[15].toInt())
    }

    @Test
    fun splitsIntoUuidAndServiceData() {
        val f = WftxFrame.power(pid, 0, true)
        assertEquals(0x574654582E2A0000L, WftxFrame.serviceUuid(f).mostSignificantBits)
        val uuid16 = ((f[16].toInt() and 0xFF) shl 8) or (f[17].toInt() and 0xFF)
        assertEquals("0000%04x".format(uuid16), WftxFrame.serviceDataUuid(f).toString().substring(0, 8))
        assertArrayEquals(f.copyOfRange(18, 24), WftxFrame.serviceData(f))
    }

    @Test
    fun pidHexRoundTrip() {
        assertEquals(pid, WftxFrame.pidFromHex("2e2a00"))
        assertEquals("2E2A00", WftxFrame.pidToHex(pid))
        assertEquals(null, WftxFrame.pidFromHex("2E2A"))
    }
}
