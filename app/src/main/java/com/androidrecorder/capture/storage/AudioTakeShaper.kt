package com.androidrecorder.capture.storage

import com.androidrecorder.capture.audio.PeakNormalizer

/**
 * What the Record tab does to a take's files once they are final, one rewrite per file at most:
 * a stereo-only take whose other input was empty keeps the live input alone, as mono, and with
 * normalisation every track gets its own peak gain (one gain across a track's parts and channels). Blocking.
 */
class AudioTakeShaper(private val rewriter: TakeWavRewriter) {
    /**
     * [monoChannel]: the live input of a stereo-only take whose other input was empty (0-based).
     * [gainsDb]: the gain applied to each normalised track. [failed]: some file could not be read or rewritten
     * and was left as recorded.
     */
    data class Outcome(val monoChannel: Int?, val gainsDb: List<Double>, val failed: Boolean) {
        val changed: Boolean get() = monoChannel != null || gainsDb.isNotEmpty()
    }

    /** [tracks]: the take's tracks as written (null: the stereo file, "inst", "mic"). */
    fun shape(take: TakeName, tracks: List<String?>, normalize: Boolean): Outcome {
        val distinct = tracks.distinct()
        val stereoOnly = distinct == listOf(null)
        if (!stereoOnly && !normalize) return Outcome(null, emptyList(), failed = false)
        var mono: Int? = null
        val gains = ArrayList<Double>()
        var failed = false
        for (track in distinct) {
            val levels = rewriter.scan(take, track)
            if (levels == null) {
                failed = true
                continue
            }
            val channel = if (stereoOnly) levels.liveChannel() else null
            val gainDb = if (normalize) PeakNormalizer.gainDb(levels.peakDbfs(channel)) else null
            if (channel == null && gainDb == null) continue
            if (rewriter.rewriteTrack(take, track, channel, gainDb?.let(PeakNormalizer::linear))) {
                mono = channel ?: mono
                gainDb?.let(gains::add)
            } else {
                failed = true
            }
        }
        return Outcome(mono, gains, failed)
    }
}
