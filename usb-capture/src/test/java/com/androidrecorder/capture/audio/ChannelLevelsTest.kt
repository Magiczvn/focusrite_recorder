package com.androidrecorder.capture.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelLevelsTest {
    /** Interleaved stereo PCM16 frames: each channel alternates +/- its amplitude (RMS = amplitude). */
    private fun stereo(frames: Int, left: Int, right: Int): ByteArray {
        val out = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val sign = if (i % 2 == 0) 1 else -1
            val l = sign * left
            val r = sign * right
            out[4 * i] = l.toByte(); out[4 * i + 1] = (l shr 8).toByte()
            out[4 * i + 2] = r.toByte(); out[4 * i + 3] = (r shr 8).toByte()
        }
        return out
    }

    private fun levels(left: Int, right: Int, frames: Int = 4800) = ChannelLevels(2).apply { add(stereo(frames, left, right)) }

    @Test
    fun rmsIsInDbfs() {
        val levels = levels(left = 16384, right = 1)
        assertEquals(-6.02, levels.rmsDbfs(0), 0.01)
        assertEquals(-90.31, levels.rmsDbfs(1), 0.01)
        assertEquals(4800, levels.frames)
    }

    @Test
    fun anEmptyInputLeavesTheOtherAsTheLiveChannel() {
        // Scarlett: unplugged input ~1 LSB (-90 dBFS), mic in a quiet room ~-80 dBFS (3 LSB).
        assertEquals(1, levels(left = 1, right = 3).liveChannel())
        assertEquals(0, levels(left = 3000, right = 1).liveChannel())
        assertEquals(0, levels(left = 3000, right = 0).liveChannel())
    }

    @Test
    fun twoLiveInputsStayStereo() {
        assertNull(levels(left = 3000, right = 200).liveChannel())
    }

    @Test
    fun twoEmptyInputsStayStereo() {
        assertNull(levels(left = 1, right = 0).liveChannel())
        assertNull(levels(left = 0, right = 0).liveChannel())
    }

    @Test
    fun aLiveChannelTooCloseToTheEmptyOneStaysStereo() {
        // 3 LSB is -80.8 dBFS, 2 LSB is -84.3 dBFS: live, but only 3.5 dB apart.
        assertNull(levels(left = 2, right = 3).liveChannel())
    }

    @Test
    fun monoOrNoFramesNeverPicksAChannel() {
        assertNull(ChannelLevels(2).liveChannel())
        assertNull(ChannelLevels(1).apply { add(byteArrayOf(0, 16)) }.liveChannel())
    }

    @Test(expected = IllegalArgumentException::class)
    fun partialFramesAreRefused() {
        ChannelLevels(2).add(ByteArray(6))
    }

    @Test
    fun peaksArePerChannelAndOverall() {
        val levels = levels(left = 16384, right = 1024)
        assertEquals(-6.02, levels.peakDbfs(0), 0.01)
        assertEquals(-30.10, levels.peakDbfs(1), 0.01)
        assertEquals(-6.02, levels.peakDbfs(), 0.01)
    }

    @Test
    fun theMostNegativeSampleIsFullScale() {
        val levels = levels(left = -32768, right = 0, frames = 1)
        assertEquals(0.0, levels.peakDbfs(0), 1e-9)
        assertEquals(Double.NEGATIVE_INFINITY, levels.peakDbfs(1), 0.0)
    }
}
