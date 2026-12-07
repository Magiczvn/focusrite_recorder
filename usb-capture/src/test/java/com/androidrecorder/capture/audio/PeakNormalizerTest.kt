package com.androidrecorder.capture.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PeakNormalizerTest {
    private fun pcm(vararg samples: Int) = ByteArray(samples.size * 2).also { out ->
        samples.forEachIndexed { i, v -> out[2 * i] = v.toByte(); out[2 * i + 1] = (v shr 8).toByte() }
    }

    private fun samples(bytes: ByteArray) = IntArray(bytes.size / 2) { (bytes[2 * it].toInt() and 0xFF) or (bytes[2 * it + 1].toInt() shl 8) }

    @Test
    fun aQuietTakeIsRaisedToTheTargetPeak() {
        // The voice take measured on 2026-12-04 peaked at -23.7 dBFS.
        assertEquals(22.7, PeakNormalizer.gainDb(-23.7)!!, 1e-9)
    }

    @Test
    fun theBoostIsCapped() {
        assertEquals(PeakNormalizer.MAX_GAIN_DB, PeakNormalizer.gainDb(-45.0)!!, 1e-9)
    }

    @Test
    fun noSignalOrAFullTakeIsLeftAlone() {
        assertNull(PeakNormalizer.gainDb(-64.3))
        // Room noise on the XLR mic, measured.
        assertNull(PeakNormalizer.gainDb(-54.6))
        assertNull(PeakNormalizer.gainDb(Double.NEGATIVE_INFINITY))
        assertNull(PeakNormalizer.gainDb(-1.2))
        assertNull(PeakNormalizer.gainDb(0.0))
    }

    @Test
    fun applyScalesRoundsAndClamps() {
        val bytes = pcm(1000, -1000, 3, 20000, -20000, 0)
        PeakNormalizer.apply(bytes, 0, bytes.size, 2.0)
        assertArrayEquals(intArrayOf(2000, -2000, 6, 32767, -32768, 0), samples(bytes))
    }

    @Test
    fun applyOnlyTouchesTheGivenRange() {
        val bytes = pcm(100, 100, 100)
        PeakNormalizer.apply(bytes, 2, 2, 10.0)
        assertArrayEquals(intArrayOf(100, 1000, 100), samples(bytes))
    }

    @Test
    fun linearAndDbRoundTrip() {
        assertEquals(2.0, PeakNormalizer.linear(PeakNormalizer.toDb(2.0)), 1e-12)
        assertEquals(10.0, PeakNormalizer.linear(20.0), 1e-12)
    }
}
