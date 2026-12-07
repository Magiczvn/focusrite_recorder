package com.androidrecorder.capture.audio

import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.concurrent.atomic.AtomicLongArray
import java.util.function.IntBinaryOperator
import kotlin.math.abs
import kotlin.math.log10

/** [peaks] are linear, per channel, since the previous snapshot. [clipCounts] are cumulative. */
data class LevelSnapshot(val peaks: List<Float>, val clipCounts: List<Long>)

/**
 * Per-channel peak and clip counter for interleaved float or 16-bit audio.
 * [process] runs on the capture thread and does not allocate; [snapshot] may be called from any thread.
 */
class LevelMeter(private val channels: Int) {
    private val peakBits = AtomicIntegerArray(channels)
    private val clipCounts = AtomicLongArray(channels)

    init {
        require(channels > 0) { "channels must be positive, was $channels" }
    }

    fun process(buffer: FloatArray, count: Int) = accumulate(count) { buffer[it] }

    /** 16-bit samples, scaled like the platform's PCM-to-float conversion (value / 32768). */
    fun process(buffer: ShortArray, count: Int) = accumulate(count) { buffer[it] * SHORT_SCALE }

    private inline fun accumulate(count: Int, sample: (Int) -> Float) {
        for (channel in 0 until channels) {
            var peak = 0f
            var clips = 0L
            var index = channel
            while (index < count) {
                val magnitude = abs(sample(index))
                if (magnitude > peak) peak = magnitude
                if (magnitude >= CLIP_LEVEL) clips++
                index += channels
            }
            // Non-negative floats order the same way as their raw bit patterns.
            peakBits.accumulateAndGet(channel, peak.toRawBits(), MAX_BITS)
            if (clips > 0) clipCounts.addAndGet(channel, clips)
        }
    }

    /** Returns the peaks seen since the last call and resets them. */
    fun snapshot(): LevelSnapshot = LevelSnapshot(
        peaks = List(channels) { Float.fromBits(peakBits.getAndSet(it, 0)) },
        clipCounts = List(channels) { clipCounts.get(it) },
    )

    companion object {
        /**
         * Positive full scale of 16-bit PCM after the platform's conversion to float. Integer capture
         * never reaches +1.0 (it tops out at 32767/32768), so a threshold of 1.0 would miss the positive rail.
         */
        const val CLIP_LEVEL = 32767f / 32768f
        private const val SHORT_SCALE = 1f / 32768f
        private val MAX_BITS = IntBinaryOperator { a, b -> if (a > b) a else b }

        fun toDbfs(linear: Float): Float =
            if (linear > 0f) 20f * log10(linear) else Float.NEGATIVE_INFINITY
    }
}
