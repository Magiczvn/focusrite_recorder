package com.androidrecorder.capture.video

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Lines a video take's sound up with its picture. Both clocks are BOOTTIME: the audio capture says
 * when one of its frames was captured, the video encoder says when the file's first frame was.
 */
object TakeTimeline {
    /** More than this between the two starts means a clock reading is wrong, not a real offset. */
    private const val MAX_LEAD_NS = 10_000_000_000L

    /**
     * How many audio frames of the take's WAV come before the video's first frame; negative when the
     * WAV starts after it. Null when either time is unknown or implausible: then the take is not synced.
     *
     * [audioFramePosition] was captured at [audioNanoTime]; WAV frame 0 is capture frame 0.
     */
    fun audioLeadFrames(audioFramePosition: Long, audioNanoTime: Long, sampleRate: Int, videoFrame0Ns: Long): Long? {
        if (sampleRate <= 0 || audioFramePosition < 0 || audioNanoTime <= 0 || videoFrame0Ns <= 0) return null
        val audio0Ns = audioNanoTime - audioFramePosition * NANOS_PER_SECOND / sampleRate
        val leadNs = videoFrame0Ns - audio0Ns
        if (abs(leadNs) > MAX_LEAD_NS) return null
        return (leadNs.toDouble() * sampleRate / NANOS_PER_SECOND).roundToLong()
    }

    fun framesToMs(frames: Long, sampleRate: Int): Double = frames * 1000.0 / sampleRate

    private const val NANOS_PER_SECOND = 1_000_000_000L
}
