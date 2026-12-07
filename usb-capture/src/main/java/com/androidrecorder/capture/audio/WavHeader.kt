package com.androidrecorder.capture.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Sample formats the recorder writes. [formatTag] is the WAVE `fmt ` format code. */
enum class SampleFormat(val bytesPerSample: Int, val formatTag: Short) {
    PCM_16(2, 1),
    FLOAT_32(4, 3),
}

/** The canonical 44-byte RIFF/WAVE header. Size fields are unsigned 32-bit. */
object WavHeader {
    const val BYTES = 44

    /** The RIFF size field also counts 36 header bytes, so the data chunk can hold this much. */
    const val MAX_DATA_BYTES = 0xFFFF_FFFFL - (BYTES - 8)

    fun build(dataBytes: Long, sampleRate: Int, channels: Int, format: SampleFormat): ByteBuffer {
        require(dataBytes in 0..MAX_DATA_BYTES) { "dataBytes out of range: $dataBytes" }
        val frameBytes = channels * format.bytesPerSample
        return ByteBuffer.allocate(BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(RIFF)
            putInt((BYTES - 8 + dataBytes).toInt())
            put(WAVE)
            put(FMT)
            putInt(FMT_CHUNK_BYTES)
            putShort(format.formatTag)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * frameBytes)
            putShort(frameBytes.toShort())
            putShort((format.bytesPerSample * 8).toShort())
            put(DATA)
            putInt(dataBytes.toInt())
            flip()
        }
    }

    private const val FMT_CHUNK_BYTES = 16
    private val RIFF = "RIFF".toByteArray(Charsets.US_ASCII)
    private val WAVE = "WAVE".toByteArray(Charsets.US_ASCII)
    private val FMT = "fmt ".toByteArray(Charsets.US_ASCII)
    private val DATA = "data".toByteArray(Charsets.US_ASCII)
}
