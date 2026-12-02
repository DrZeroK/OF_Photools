package com.zerok.lighthub.ble

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ScreensaverTransferTest {
    /** A fake console: records each 0x08 payload and answers with [answer] (null = stay silent). */
    private class Console(val answer: (attempt: Int, payload: ByteArray) -> Int?) {
        val acks = MutableSharedFlow<Pair<Int, Int>>(extraBufferCapacity = 8)
        val sent = mutableListOf<ByteArray>()
        private var sequence = 0
        suspend fun send(type: Int, payload: ByteArray): Int {
            assertEquals(8, type)
            sent += payload
            val seq = ++sequence and 0xff
            answer(sent.size, payload)?.let { acks.emit(seq to it) }
            return seq
        }
    }

    private fun header(payload: ByteArray) = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).let { it.int to it.int }

    @Test
    fun sendsTheImageInAckedChunksThatReassemble() = runBlocking {
        val jpeg = ByteArray(SCREENSAVER_CHUNK * 2 + 7) { it.toByte() }
        val console = Console { _, _ -> 0 }
        val progress = mutableListOf<Int>()
        assertEquals(0, sendScreensaverChunks(console::send, console.acks, jpeg) { progress += it })
        assertEquals(3, console.sent.size)
        val rebuilt = ByteArray(jpeg.size)
        for (payload in console.sent) {
            val (total, offset) = header(payload)
            assertEquals(jpeg.size, total)
            payload.copyInto(rebuilt, offset, 8)
        }
        assertArrayEquals(jpeg, rebuilt)
        assertEquals(listOf(49, 99, 100), progress)
    }

    @Test
    fun resendsAChunkTheConsoleMissed() = runBlocking {
        val console = Console { attempt, _ -> if (attempt == 1) null else 0 }
        assertEquals(0, sendScreensaverChunks(console::send, console.acks, ByteArray(10), timeoutMillis = 50) {})
        assertEquals(2, console.sent.size)
        assertArrayEquals(console.sent[0], console.sent[1])
    }

    @Test
    fun stopsAtTheFirstRefusalAndGivesUpOnSilence() = runBlocking {
        val refusing = Console { _, _ -> 3 }
        assertEquals(3, sendScreensaverChunks(refusing::send, refusing.acks, ByteArray(SCREENSAVER_CHUNK * 3), timeoutMillis = 50) {})
        assertEquals(1, refusing.sent.size)
        val silent = Console { _, _ -> null }
        assertNull(sendScreensaverChunks(silent::send, silent.acks, ByteArray(10), timeoutMillis = 50) {})
        assertEquals(3, silent.sent.size)
    }

    @Test
    fun emptyImageIsOneClearFrame() = runBlocking {
        val console = Console { _, _ -> 0 }
        assertEquals(0, sendScreensaverChunks(console::send, console.acks, ByteArray(0)) {})
        assertEquals(listOf(0 to 0), console.sent.map(::header))
        assertEquals(8, console.sent.single().size)
    }
}
