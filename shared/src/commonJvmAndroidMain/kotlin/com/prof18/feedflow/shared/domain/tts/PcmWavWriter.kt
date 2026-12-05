package com.prof18.feedflow.shared.domain.tts

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

object PcmWavWriter {
    private const val HEADER_SIZE = 44
    private const val RIFF_CHUNK_BASE = 36
    private const val FMT_CHUNK_SIZE = 16
    private const val PCM_FORMAT: Short = 1
    private const val MONO_CHANNELS: Short = 1
    private const val BITS_PER_SAMPLE: Short = 16
    private const val BYTES_PER_SAMPLE = 2
    private const val SAMPLE_SCALE = 32_767f
    private const val SAMPLE_DIVISOR = 32_768f
    private const val BYTE_MASK = 0xFF
    private const val SHIFT_8 = 8
    private const val CHUNK_HEADER_SIZE = 8
    private const val RIFF_HEADER_SIZE = 12
    private const val FMT_SAMPLE_RATE_OFFSET = 4
    private const val FMT_MIN_SIZE = 16

    fun floatToPcm16(samples: FloatArray): ByteArray {
        val pcm = ByteArray(samples.size * BYTES_PER_SAMPLE)
        var offset = 0
        for (sample in samples) {
            val clamped = sample.coerceIn(-1f, 1f)
            val intSample = (clamped * SAMPLE_SCALE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[offset++] = (intSample and BYTE_MASK).toByte()
            pcm[offset++] = ((intSample shr SHIFT_8) and BYTE_MASK).toByte()
        }
        return pcm
    }

    fun writeWav(samples: FloatArray, sampleRate: Int, destination: File) {
        val pcm = floatToPcm16(samples)
        writePcm16Wav(pcm, sampleRate, destination)
    }

    fun writePcm16Wav(pcmBytes: ByteArray, sampleRate: Int, destination: File) {
        destination.parentFile?.mkdirs()
        val dataSize = pcmBytes.size
        val byteRate = sampleRate * MONO_CHANNELS.toInt() * BYTES_PER_SAMPLE
        val blockAlign = (MONO_CHANNELS.toInt() * BYTES_PER_SAMPLE).toShort()
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(RIFF_CHUNK_BASE + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(FMT_CHUNK_SIZE)
            putShort(PCM_FORMAT)
            putShort(MONO_CHANNELS)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(BITS_PER_SAMPLE)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        FileOutputStream(destination).use { out ->
            out.write(header)
            out.write(pcmBytes)
        }
    }

    fun readPcm16Wav(source: File): Pair<FloatArray, Int> {
        val bytes = source.readBytes()
        require(bytes.size >= HEADER_SIZE) { "WAV file too short: ${source.name}" }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = RIFF_HEADER_SIZE
        var sampleRate = 0
        var dataOffset = -1
        var dataLength = 0

        while (offset + CHUNK_HEADER_SIZE <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buffer.getInt(offset + 4).coerceAtLeast(0)
            val bodyStart = offset + CHUNK_HEADER_SIZE
            if (chunkId == "fmt " && chunkSize >= FMT_MIN_SIZE && bodyStart + FMT_MIN_SIZE <= bytes.size) {
                sampleRate = buffer.getInt(bodyStart + FMT_SAMPLE_RATE_OFFSET)
            } else if (chunkId == "data") {
                dataOffset = bodyStart
                dataLength = chunkSize.coerceAtMost(bytes.size - bodyStart)
                break
            }
            offset = bodyStart + chunkSize + (chunkSize and 1)
        }

        require(sampleRate > 0 && dataOffset >= 0) { "Invalid PCM16 WAV header in ${source.name}" }
        val sampleCount = dataLength / BYTES_PER_SAMPLE
        val samples = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            samples[i] = buffer.getShort(dataOffset + i * BYTES_PER_SAMPLE) / SAMPLE_DIVISOR
        }
        return samples to sampleRate
    }
}
