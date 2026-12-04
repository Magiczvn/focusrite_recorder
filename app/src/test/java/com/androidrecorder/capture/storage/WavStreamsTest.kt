package com.androidrecorder.capture.storage

import com.androidrecorder.capture.audio.ChannelLevels
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WavStreamsTest {
    /** Interleaved stereo PCM16 counting up from 0: frame i holds 2i (ch1) and 2i+1 (ch2). */
    private fun stereo(frames: Int) = ByteArray(frames * 4) { i -> if (i % 2 == 0) (i / 2).toByte() else 0 }

    /** Returns at most 3 bytes per read, so frames arrive split across reads. */
    private fun trickle(bytes: ByteArray): InputStream = object : FilterInputStream(ByteArrayInputStream(bytes)) {
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 3))
    }

    private fun samples(bytes: ByteArray) = ShortArray(bytes.size / 2) { ((bytes[2 * it].toInt() and 0xFF) or (bytes[2 * it + 1].toInt() shl 8)).toShort() }

    @Test
    fun copyKeepsOneChannelAsMono() {
        val out = ByteArrayOutputStream()
        WavStreams.copyFrames(trickle(stereo(5)), out, frames = 4, channels = 2, onlyChannel = 1)
        assertArrayEquals(shortArrayOf(1, 3, 5, 7), samples(out.toByteArray()))
    }

    @Test
    fun copyWithoutAChannelKeepsEveryByte() {
        val out = ByteArrayOutputStream()
        WavStreams.copyFrames(trickle(stereo(3)), out, frames = 3, channels = 2, onlyChannel = null)
        assertArrayEquals(stereo(3), out.toByteArray())
    }

    @Test(expected = IOException::class)
    fun copyPastTheEndFails() {
        WavStreams.copyFrames(ByteArrayInputStream(stereo(2)), ByteArrayOutputStream(), frames = 3, channels = 2, onlyChannel = 0)
    }

    @Test
    fun scanAddsTheGivenFrames() {
        val levels = ChannelLevels(2)
        WavStreams.scan(trickle(stereo(6)), frames = 4, levels = levels)
        assertEquals(4, levels.frames)
    }

    @Test
    fun copyAppliesTheGainAfterPickingTheChannel() {
        val out = ByteArrayOutputStream()
        WavStreams.copyFrames(trickle(stereo(3)), out, frames = 3, channels = 2, onlyChannel = 0, gain = 3.0)
        assertArrayEquals(shortArrayOf(0, 6, 12), samples(out.toByteArray()))
    }
}
