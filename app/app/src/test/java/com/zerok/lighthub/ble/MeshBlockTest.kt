package com.zerok.lighthub.ble

import com.zerok.lighthub.mesh.nordic.NordicMeshStack
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MeshBlockTest {
    @Test
    fun layoutMatchesTheConsoleParser() {
        // firmware/console/main/main.c read_mesh_block reads these offsets.
        val credentials = NordicMeshStack.ConsoleCredentials(
            element = 0x0102,
            appKey = ByteArray(16) { 0x11 },
            netKey = ByteArray(16) { 0x22 },
            ivIndex = 0x12345678,
            uuid = "",
        )
        val block = meshBlock(credentials, nanlink = null)
        assertEquals(43, block.size)
        assertArrayEquals(byteArrayOf(0x02, 0x01), block.copyOfRange(0, 2))
        assertArrayEquals(ByteArray(16) { 0x11 }, block.copyOfRange(2, 18))
        assertArrayEquals(ByteArray(16) { 0x22 }, block.copyOfRange(18, 34))
        assertArrayEquals(byteArrayOf(0x78, 0x56, 0x34, 0x12), block.copyOfRange(34, 38))
        assertArrayEquals(byteArrayOf(0xF0.toByte(), 0x7F), block.copyOfRange(38, 40))
        assertArrayEquals(byteArrayOf(0, 0, 0), block.copyOfRange(40, 43))
    }
}
