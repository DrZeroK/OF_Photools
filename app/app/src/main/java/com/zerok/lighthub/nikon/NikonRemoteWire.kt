package com.zerok.lighthub.nikon

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal val REMOTE_PAIR = UUID.fromString("00002087-3dd4-4255-8d62-6dc7b9bd5561")
internal val REMOTE_STATUS = UUID.fromString("00002084-3dd4-4255-8d62-6dc7b9bd5561")
internal val REMOTE_BUTTON = UUID.fromString("00002083-3dd4-4255-8d62-6dc7b9bd5561")

// Matches the ML-L7 exchange in firmware/console/main/radio.c.
internal object NikonRemoteWire {
    fun hello(identity: Int, nonce: Int): ByteArray =
        ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
            .put(1).putLong(1L shl 56).putInt(identity).putInt(nonce).array()

    fun accepts(reply: ByteArray, stage: Int): Boolean =
        reply.size == 17 && reply[0].toInt() == stage &&
            when (stage) {
                2 -> (1..16).all { reply[it] == 0.toByte() }
                4 -> (1..8).all { reply[it] == 0.toByte() }
                else -> false
            }

    fun button(video: Boolean, pressed: Boolean): ByteArray =
        byteArrayOf(if (video) 3 else 2, if (pressed) 2 else 0)
}
