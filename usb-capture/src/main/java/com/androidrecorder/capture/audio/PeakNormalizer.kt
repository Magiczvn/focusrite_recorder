package com.androidrecorder.capture.audio

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Peak normalisation of 16-bit takes: one gain for the whole take (every part, every kept channel) that
 * brings its loudest sample to [TARGET_PEAK_DBFS], so nothing clips and the balance between inputs stays.
 * This raises the noise floor by the same amount: the Scarlett's gain knob is the better place for gain.
 */
object PeakNormalizer {
    const val TARGET_PEAK_DBFS = -1.0

    /**
     * A take of room noise alone is not blown up: below this peak there is nothing to normalise. The XLR mic
     * in a quiet room peaked at -54.6 dBFS on the S22 (2026-12-04); voice takes peaked at -31.5 dBFS or louder.
     */
    const val NO_SIGNAL_DBFS = -50.0

    /** Caps the boost for very quiet takes. */
    const val MAX_GAIN_DB = 30.0

    /** Smaller boosts are not worth rewriting the file for. */
    const val MIN_GAIN_DB = 0.5

    private const val MAX_SAMPLE = 32767
    private const val MIN_SAMPLE = -32768

    /** The gain in dB that brings [peakDbfs] to the target, capped; null when there is nothing to do. */
    fun gainDb(peakDbfs: Double): Double? {
        if (peakDbfs.isNaN() || peakDbfs < NO_SIGNAL_DBFS) return null
        val db = minOf(TARGET_PEAK_DBFS - peakDbfs, MAX_GAIN_DB)
        return db.takeIf { it >= MIN_GAIN_DB }
    }

    fun linear(gainDb: Double): Double = 10.0.pow(gainDb / 20)

    fun toDb(linear: Double): Double = 20 * log10(linear)

    /** Multiplies [length] bytes of little-endian PCM16 in [pcm] at [offset] by [gain], rounding and clamping. */
    fun apply(pcm: ByteArray, offset: Int, length: Int, gain: Double) {
        require(length % 2 == 0) { "length $length is not whole samples" }
        var at = offset
        val end = offset + length
        while (at < end) {
            val sample = (pcm[at].toInt() and 0xFF) or (pcm[at + 1].toInt() shl 8)
            val scaled = (sample * gain).roundToInt().coerceIn(MIN_SAMPLE, MAX_SAMPLE)
            pcm[at] = scaled.toByte()
            pcm[at + 1] = (scaled shr 8).toByte()
            at += 2
        }
    }
}
