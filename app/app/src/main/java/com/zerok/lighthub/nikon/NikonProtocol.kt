package com.zerok.lighthub.nikon

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.roundToInt

// Wire reference: https://github.com/hurui200320/nsg/blob/master/doc/nikon-z-gps.md
internal object NikonProtocol {
    const val COMPANY = 0x0399
    val SERVICE = uuid(0xde00)
    val PAIR = uuid(0x2000)
    val ID = uuid(0x2002)
    val GEO = uuid(0x2007)
    val STATUS = uuid(0x2008)

    private fun uuid(short: Int) = UUID.fromString("0000${short.toString(16)}-3dd4-4255-8d62-6dc7b9bd5561")

    private val salts = longArrayOf(
        0x704066e40433d552, 0xed4b8fac15f7e47buL.toLong(), 0x24471f118b5ea1fc,
        0x05960c312b8c7f41, 0xfda588c1eba8b1f3uL.toLong(), 0x991660561bd3d550uL.toLong(),
        0xcd32687fa9e28a30uL.toLong(), 0x2a8fe834dec7ebf4,
    )

    fun stage1(timestamp: Long, device: Int, nonce: Int): ByteArray =
        ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
            .put(1).putLong(timestamp).putInt(device).putInt(nonce).array()

    fun stage3(hello: ByteArray, challenge: ByteArray): ByteArray? {
        if (hello.size != 17 || hello[0] != 1.toByte() || challenge.size != 17 || challenge[0] != 2.toByte()) return null
        // The Blowfish block words are the bytes as sent on the wire, interpreted in big-endian order.
        val ours = ByteBuffer.wrap(hello).getLong(1)
        val theirs = ByteBuffer.wrap(challenge).getLong(1)
        val expected = ByteBuffer.wrap(challenge).getLong(9)
        val cipher = Cipher.getInstance("Blowfish/ECB/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(byteArrayOf(-1, -1, -86, 85, 17, 34, 51, 0), "Blowfish"))
        }
        fun hash(first: Long, second: Long, third: Long): Long {
            var state = 0x0102030405060708L
            for (block in longArrayOf(first, second, third)) {
                state = ByteBuffer.wrap(cipher.doFinal(ByteBuffer.allocate(8).putLong(block xor state).array())).long
            }
            return state
        }
        val salt = salts.firstOrNull { hash(it, theirs, ours) == expected } ?: return null
        return ByteBuffer.allocate(17).put(3).putLong(ours).putLong(hash(salt, ours, theirs)).array()
    }

    fun advertisedIdentity(bytes: ByteArray?): Int? =
        bytes?.takeIf { it.size >= 4 }?.let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).int }

    fun geo(latitude: Double, longitude: Double, altitude: Double, satellites: Int, time: Instant): ByteArray {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0 && altitude.isFinite())
        val utc = time.atOffset(ZoneOffset.UTC)
        require(utc.year in 1..65535)
        return ByteBuffer.allocate(41).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x007f)
            coordinate(latitude, 'N', 'S')
            coordinate(longitude, 'E', 'W')
            put(satellites.coerceIn(0, 255).toByte())
            put(if (altitude < 0) 'M'.code.toByte() else 'P'.code.toByte())
            putShort(abs(altitude).roundToInt().coerceAtMost(65535).toShort())
            putShort(utc.year.toShort())
            put(utc.monthValue.toByte()).put(utc.dayOfMonth.toByte())
            put(utc.hour.toByte()).put(utc.minute.toByte()).put(utc.second.toByte())
            put((utc.nano / 10_000_000).toByte()).put(1)
            put("WGS-84".toByteArray(Charsets.US_ASCII))
        }.array()
    }

    private fun ByteBuffer.coordinate(value: Double, positive: Char, negative: Char) {
        val units = (abs(value) * 600_000).roundToInt()
        put((if (value < 0) negative else positive).code.toByte())
        put((units / 600_000).toByte())
        put((units / 10_000 % 60).toByte())
        put((units / 100 % 100).toByte())
        put((units % 100).toByte())
    }
}
