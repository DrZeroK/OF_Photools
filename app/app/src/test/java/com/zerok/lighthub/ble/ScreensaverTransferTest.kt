package com.zerok.lighthub.ble

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

class ScreensaverTransferTest {
    /** A fake console: records each payload and answers with [answer] (null = stay silent). */
    private class Console(val answer: (attempt: Int, type: Int, payload: ByteArray) -> Int?) {
        val acks = MutableSharedFlow<Pair<Int, Int>>(extraBufferCapacity = 8)
        val sent = mutableListOf<Pair<Int, ByteArray>>()
        private var sequence = 0
        suspend fun send(type: Int, payload: ByteArray): Int {
            sent += type to payload
            val seq = ++sequence and 0xff
            answer(sent.size, type, payload)?.let { acks.emit(seq to it) }
            return seq
        }
    }

    private fun ints(payload: ByteArray) = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)

    private suspend fun send(console: Console, data: ByteArray, timeout: Long = 3_000) =
        sendBlobChunks(console::send, console.acks, 0x0a, 0x0b, 0x0c, data, timeoutMillis = timeout) {}

    @Test
    fun sendsBeginChunksAndEndThatReassemble() = runBlocking {
        val data = ByteArray(BLOB_CHUNK * 2 + 7) { it.toByte() }
        val console = Console { _, _, _ -> 0 }
        assertEquals(0, send(console, data))
        assertEquals(5, console.sent.size)
        assertEquals(0x0a, console.sent.first().first)
        assertEquals(0x0c, console.sent.last().first)
        assertEquals(data.size, ints(console.sent.first().second).int)
        val rebuilt = ByteArray(data.size)
        for ((type, payload) in console.sent.drop(1).dropLast(1)) {
            assertEquals(0x0b, type)
            val buffer = ints(payload)
            val offset = buffer.int
            payload.copyInto(rebuilt, offset, 4)
        }
        assertArrayEquals(data, rebuilt)
        val crc = CRC32().apply { update(data) }.value
        assertEquals(crc, ints(console.sent.last().second).int.toLong() and 0xffffffffL)
    }

    @Test
    fun resendsAFrameTheConsoleMissed() = runBlocking {
        val console = Console { attempt, _, _ -> if (attempt == 2) null else 0 }
        assertEquals(0, send(console, ByteArray(BLOB_CHUNK + 1), 50))
        assertEquals(5, console.sent.size)
        assertEquals(console.sent[1], console.sent[2])
    }

    @Test
    fun stopsAtTheFirstRefusalAndGivesUpOnSilence() = runBlocking {
        val refusing = Console { _, _, _ -> 4 }
        assertEquals(4, send(refusing, ByteArray(BLOB_CHUNK * 3), 50))
        assertEquals(1, refusing.sent.size)
        val silent = Console { _, _, _ -> null }
        assertNull(send(silent, ByteArray(10), 50))
        assertEquals(3, silent.sent.size)
    }
}
