package com.androidrecorder.capture.audio

import android.media.AudioRecord
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads one block in the capture encoding and forwards it to the meter and the writer.
 * PCM_16 stays 16-bit end to end; the other encodings arrive as float.
 * All buffers are allocated here, once; [read] and [forward] allocate nothing.
 */
internal class PcmBlockReader(private val encoding: CaptureEncoding, samples: Int, private val channels: Int) {
    private val shorts: ShortArray? = if (encoding == CaptureEncoding.PCM_16) ShortArray(samples) else null
    private val floats: FloatArray? = if (shorts == null) FloatArray(samples) else null
    private val bytes: ByteBuffer? = when (encoding) {
        CaptureEncoding.PCM_32, CaptureEncoding.PCM_24_PACKED ->
            ByteBuffer.allocateDirect(samples * encoding.bytesPerSample).order(ByteOrder.LITTLE_ENDIAN)
        CaptureEncoding.PCM_16, CaptureEncoding.FLOAT -> null
    }

    /** Returns the number of whole-frame samples read, or a negative [AudioRecord] error code. */
    fun read(record: AudioRecord): Int {
        shorts?.let { return record.read(it, 0, it.size, AudioRecord.READ_BLOCKING) }
        val out = checkNotNull(floats)
        val buf = bytes ?: return record.read(out, 0, out.size, AudioRecord.READ_BLOCKING)
        val byteCount = record.read(buf, buf.capacity(), AudioRecord.READ_BLOCKING)
        if (byteCount <= 0) return byteCount
        return PcmConversion.toFloat(encoding, buf, byteCount, out, channels)
    }

    /** Meters and queues the last [count] samples read. Returns false if the writer dropped the block. */
    fun forward(count: Int, meter: LevelMeter, writer: WavWriter): Boolean {
        shorts?.let {
            meter.process(it, count)
            return writer.offer(it, count)
        }
        val out = checkNotNull(floats)
        meter.process(out, count)
        return writer.offer(out, count)
    }
}

/** Little-endian integer PCM to float in [-1, 1). Pure, so it is covered by JVM tests. */
internal object PcmConversion {
    private const val INT32_SCALE = 1f / 2_147_483_648f
    private const val INT24_SCALE = 1f / 8_388_608f

    /** Converts the whole frames in the first [byteCount] bytes of [src]; returns the sample count written. */
    fun toFloat(encoding: CaptureEncoding, src: ByteBuffer, byteCount: Int, out: FloatArray, channels: Int): Int {
        require(encoding == CaptureEncoding.PCM_32 || encoding == CaptureEncoding.PCM_24_PACKED) {
            "only packed integer encodings are converted, not $encoding"
        }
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
            CaptureEncoding.PCM_16, CaptureEncoding.FLOAT -> Unit
        }
        return samples
    }
}
