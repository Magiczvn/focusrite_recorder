package com.androidrecorder.capture.storage

import com.androidrecorder.capture.audio.ChannelLevels
import com.androidrecorder.capture.audio.PeakNormalizer
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Stream steps of a WAV rewrite, on 16-bit PCM data. Blocking. */
internal object WavStreams {
    private const val BUFFER_BYTES = 256 * 1024
    private const val BYTES_PER_SAMPLE = 2

    fun skipFully(src: InputStream, bytes: Long) {
        var left = bytes
        while (left > 0) {
            val skipped = src.skip(left)
            if (skipped <= 0) throw IOException("the WAV ended early")
            left -= skipped
        }
    }

    fun writeZeros(dst: OutputStream, bytes: Long) {
        val zeros = ByteArray(BUFFER_BYTES)
        var left = bytes
        while (left > 0) {
            val count = minOf(left, zeros.size.toLong()).toInt()
            dst.write(zeros, 0, count)
            left -= count
        }
    }

    /**
     * Copies [frames] frames of [channels]-channel PCM16; with [onlyChannel] writes that channel alone, and
     * with [gain] (linear) scales every sample (see [PeakNormalizer.apply]).
     */
    fun copyFrames(src: InputStream, dst: OutputStream, frames: Long, channels: Int, onlyChannel: Int?, gain: Double? = null) {
        val frameBytes = channels * BYTES_PER_SAMPLE
        val buffer = ByteArray(BUFFER_BYTES / frameBytes * frameBytes)
        val mono = if (onlyChannel == null) null else ByteArray(buffer.size / channels)
        forEachChunk(src, buffer, frames * frameBytes) { count ->
            val (out, outBytes) = if (mono == null) buffer to count else mono to pickChannel(buffer, count, channels, onlyChannel!!, mono)
            gain?.let { PeakNormalizer.apply(out, 0, outBytes, it) }
            dst.write(out, 0, outBytes)
        }
    }

    /** Writes [channel] of the [count] interleaved bytes in [buffer] to [mono]; returns the bytes written. */
    private fun pickChannel(buffer: ByteArray, count: Int, channels: Int, channel: Int, mono: ByteArray): Int {
        val frameBytes = channels * BYTES_PER_SAMPLE
        var from = channel * BYTES_PER_SAMPLE
        val out = count / channels
        for (at in 0 until out step BYTES_PER_SAMPLE) {
            mono[at] = buffer[from]
            mono[at + 1] = buffer[from + 1]
            from += frameBytes
        }
        return out
    }

    /** Adds [frames] frames of PCM16 from [src] to [levels]. */
    fun scan(src: InputStream, frames: Long, levels: ChannelLevels) {
        val frameBytes = levels.channels * BYTES_PER_SAMPLE
        val buffer = ByteArray(BUFFER_BYTES / frameBytes * frameBytes)
        forEachChunk(src, buffer, frames * frameBytes) { count -> levels.add(buffer, 0, count) }
    }

    /** Fills [buffer] completely (except the last chunk) until [bytes] are read; every chunk is whole frames. */
    private inline fun forEachChunk(src: InputStream, buffer: ByteArray, bytes: Long, onChunk: (Int) -> Unit) {
        var left = bytes
        while (left > 0) {
            val want = minOf(left, buffer.size.toLong()).toInt()
            var filled = 0
            while (filled < want) {
                val count = src.read(buffer, filled, want - filled)
                if (count < 0) throw IOException("the WAV ended early")
                filled += count
            }
            onChunk(want)
            left -= want
        }
    }
}
