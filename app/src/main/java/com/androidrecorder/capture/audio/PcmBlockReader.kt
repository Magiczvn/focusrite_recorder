package com.androidrecorder.capture.audio

import android.media.AudioRecord
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads one block in the capture encoding and exposes it as float samples in [out].
 * All buffers are allocated here, once; [read] allocates nothing.
 */
internal class PcmBlockReader(private val encoding: CaptureEncoding, samples: Int, private val channels: Int) {
    val out = FloatArray(samples)
    private val bytes: ByteBuffer? = if (encoding == CaptureEncoding.FLOAT) {
        null
    } else {
        ByteBuffer.allocateDirect(samples * encoding.bytesPerSample).order(ByteOrder.LITTLE_ENDIAN)
    }

    /** Returns the number of whole-frame samples now in [out], or a negative [AudioRecord] error code. */
    fun read(record: AudioRecord): Int {
        val buf = bytes ?: return record.read(out, 0, out.size, AudioRecord.READ_BLOCKING)
        val byteCount = record.read(buf, buf.capacity(), AudioRecord.READ_BLOCKING)
        if (byteCount <= 0) return byteCount
        return PcmConversion.toFloat(encoding, buf, byteCount, out, channels)
    }
}

/** Little-endian integer PCM to float in [-1, 1). Pure, so it is covered by JVM tests. */
internal object PcmConversion {
    private const val INT32_SCALE = 1f / 2_147_483_648f
    private const val INT24_SCALE = 1f / 8_388_608f

    /** Converts the whole frames in the first [byteCount] bytes of [src]; returns the sample count written. */
    fun toFloat(encoding: CaptureEncoding, src: ByteBuffer, byteCount: Int, out: FloatArray, channels: Int): Int {
        require(encoding != CaptureEncoding.FLOAT) { "float blocks need no conversion" }
        require(src.order() == ByteOrder.LITTLE_ENDIAN) { "PCM from AudioRecord is little-endian" }
        val bps = encoding.bytesPerSample
        val available = minOf(byteCount, src.capacity()) / bps
        val samples = minOf(available, out.size) / channels * channels
        when (encoding) {
            CaptureEncoding.PCM_32 -> for (i in 0 until samples) out[i] = src.getInt(i * 4) * INT32_SCALE
            CaptureEncoding.PCM_24_PACKED -> for (i in 0 until samples) {
                val o = i * 3
                val value = (src.get(o).toInt() and 0xFF) or
                    ((src.get(o + 1).toInt() and 0xFF) shl 8) or
                    (src.get(o + 2).toInt() shl 16)
                out[i] = value * INT24_SCALE
            }
            CaptureEncoding.FLOAT -> Unit
        }
        return samples
    }
}
