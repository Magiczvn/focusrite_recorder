package com.androidrecorder.capture.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Whole-take RMS per channel of interleaved 16-bit PCM, to tell a stereo take that really holds one
 * input (the other Scarlett input unplugged) from a real two-input take. Not thread-safe.
 *
 * Measured on the Scarlett Solo 4th Gen (captures/, 2026-12-04): an input with nothing plugged in reads
 * about -90 dBFS RMS (1 LSB of noise); the XLR mic in a quiet room reads -78 dBFS or more.
 */
class ChannelLevels(val channels: Int) {
    private val sumSquares = DoubleArray(channels)
    private val peaks = IntArray(channels)
    var frames = 0L
        private set

    init {
        require(channels > 0) { "channels must be positive, was $channels" }
    }

    /** Adds [length] bytes of whole little-endian PCM16 frames from [pcm] at [offset]. */
    fun add(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset) {
        val frameBytes = channels * BYTES_PER_SAMPLE
        require(length % frameBytes == 0) { "length $length is not whole frames of $frameBytes bytes" }
        var at = offset
        val end = offset + length
        while (at < end) {
            for (ch in 0 until channels) {
                val sample = (pcm[at].toInt() and 0xFF) or (pcm[at + 1].toInt() shl 8)
                sumSquares[ch] += sample.toDouble() * sample
                val magnitude = abs(sample)
                if (magnitude > peaks[ch]) peaks[ch] = magnitude
                at += BYTES_PER_SAMPLE
            }
        }
        frames += length / frameBytes
    }

    /** RMS of [channel] in dBFS (full scale = 32768); negative infinity for digital silence or no frames. */
    fun rmsDbfs(channel: Int): Double {
        if (frames == 0L) return Double.NEGATIVE_INFINITY
        val rms = sqrt(sumSquares[channel] / frames) / FULL_SCALE
        return if (rms == 0.0) Double.NEGATIVE_INFINITY else 20 * log10(rms)
    }

    /** Sample peak of [channel] in dBFS, or of the loudest channel when null; negative infinity for digital silence. */
    fun peakDbfs(channel: Int? = null): Double {
        val peak = channel?.let { peaks[it] } ?: peaks.max()
        return if (peak == 0) Double.NEGATIVE_INFINITY else 20 * log10(peak / FULL_SCALE)
    }

    /**
     * The one channel with sound in a two-channel take whose other channel is empty; null when both
     * have sound, both are empty, or the take is not stereo. Null keeps the take as recorded.
     */
    fun liveChannel(): Int? {
        if (channels != 2 || frames == 0L) return null
        val levels = DoubleArray(channels) { rmsDbfs(it) }
        val live = levels.indices.filter { levels[it] >= EMPTY_RMS_DBFS }
        val keep = live.singleOrNull() ?: return null
        val empty = 1 - keep
        return keep.takeIf { levels[keep] - levels[empty] >= MIN_MARGIN_DB }
    }

    companion object {
        /** Below this RMS a channel counts as empty: about 2 LSB, inaudible on any playback. */
        const val EMPTY_RMS_DBFS = -84.0

        /** The live channel must be this much louder, so a take near the threshold is never cut. */
        const val MIN_MARGIN_DB = 6.0

        private const val BYTES_PER_SAMPLE = 2
        private const val FULL_SCALE = 32768.0
    }
}
