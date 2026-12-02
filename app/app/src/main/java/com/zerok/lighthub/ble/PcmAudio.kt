package com.zerok.lighthub.ble

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Decodes any audio [uri] into the console's boot-sound format: 16 kHz mono s16le PCM.
 * The console's `sound` partition takes 4 KiB…256 KiB, so the result is padded to 4 KiB and capped.
 */
internal suspend fun pcm16kMono(context: Context, uri: Uri, maxBytes: Int = 256 * 1024): ByteArray =
    withContext(Dispatchers.Default) {
        val extractor = MediaExtractor()
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: error("无法读取音频")
        try {
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("没有音频轨道")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            val samples = ShortSink()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            try {
                decoder.configure(format, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    if (!inputDone) {
                        val index = decoder.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val buffer = decoder.getInputBuffer(index)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val index = decoder.dequeueOutputBuffer(info, 10_000)
                    if (index >= 0) {
                        val output = decoder.outputFormat
                        rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        val encoding = if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        val buffer = decoder.getOutputBuffer(index)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.nativeOrder())
                        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                            val floats = buffer.asFloatBuffer()
                            while (floats.hasRemaining()) {
                                samples.add((floats.get().coerceIn(-1f, 1f) * 32767).roundToInt().toShort())
                            }
                        } else {
                            val shorts = buffer.asShortBuffer()
                            while (shorts.hasRemaining()) samples.add(shorts.get())
                        }
                        decoder.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val output = decoder.outputFormat
                        rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            } finally {
                runCatching { decoder.stop() }
                decoder.release()
            }
            // Down-mix to mono, resample to 16 kHz, then cut to the console's 256 KiB.
            val source = samples.toArray()
            val frames = if (channels > 0) source.size / channels else 0
            val maxFrames = maxBytes / 2
            val targetFrames = min((frames.toLong() * 16_000 / rate.coerceAtLeast(1)).toInt().coerceAtLeast(0), maxFrames)
            val pcm = ByteArrayOutputStream(targetFrames * 2)
            val little = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until targetFrames) {
                val position = i.toDouble() * rate / 16_000
                val a = position.toInt().coerceIn(0, (frames - 1).coerceAtLeast(0))
                val b = (a + 1).coerceAtMost((frames - 1).coerceAtLeast(0))
                val t = position - position.toLong()
                fun monoAt(frame: Int): Double {
                    if (frame !in 0 until frames) return 0.0
                    var sum = 0.0
                    for (c in 0 until channels.coerceAtLeast(1)) sum += source[frame * channels + c]
                    return sum / channels.coerceAtLeast(1)
                }
                val value = (monoAt(a) * (1 - t) + monoAt(b) * t).roundToLong()
                little.clear()
                little.putShort(value.coerceIn(-32768, 32767).toShort())
                pcm.write(little.array(), 0, 2)
            }
            val bytes = pcm.toByteArray()
            if (bytes.size >= 4096) bytes else bytes.copyOf(4096)
        } finally {
            extractor.release()
            afd.close()
        }
    }

private class ShortSink {
    private var data = ShortArray(16_384)
    private var size = 0

    fun add(value: Short) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): ShortArray = data.copyOf(size)
}
