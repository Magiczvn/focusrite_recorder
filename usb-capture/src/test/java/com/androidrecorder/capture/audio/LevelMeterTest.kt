package com.androidrecorder.capture.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class LevelMeterTest {

    @Test
    fun reportsPeakMagnitudePerChannel() {
        val meter = LevelMeter(channels = 2)
        meter.process(floatArrayOf(0.1f, -0.9f, -0.5f, 0.2f, 0.3f, 0.0f), 6)

        val snapshot = meter.snapshot()
        assertEquals(listOf(0.5f, 0.9f), snapshot.peaks)
        assertEquals(listOf(0L, 0L), snapshot.clipCounts)
    }

    @Test
    fun peakAccumulatesAcrossBlocksUntilSnapshotThenResets() {
        val meter = LevelMeter(channels = 1)
        meter.process(floatArrayOf(0.2f, 0.7f), 2)
        meter.process(floatArrayOf(0.4f, 0.1f), 2)

        assertEquals(listOf(0.7f), meter.snapshot().peaks)
        assertEquals(listOf(0f), meter.snapshot().peaks)
    }

    @Test
    fun onlyTheFirstCountSamplesAreRead() {
        val meter = LevelMeter(channels = 2)
        meter.process(floatArrayOf(0.1f, 0.2f, 0.9f, 0.9f), 2)

        assertEquals(listOf(0.1f, 0.2f), meter.snapshot().peaks)
    }

    @Test
    fun clipCountIsCumulativeAndPerChannel() {
        val meter = LevelMeter(channels = 2)
        meter.process(floatArrayOf(1.0f, 0.5f, -1.2f, 0.99f), 4)
        meter.snapshot()
        meter.process(floatArrayOf(0.1f, -1.0f), 2)

        assertEquals(listOf(2L, 1L), meter.snapshot().clipCounts)
    }

    @Test
    fun positiveFullScaleFromIntegerPcmCountsAsClipped() {
        val meter = LevelMeter(channels = 1)
        // +32767 and -32768 as the platform delivers them after int16 -> float conversion.
        meter.process(floatArrayOf(32767f / 32768f, -1.0f, 32766f / 32768f), 3)

        assertEquals(listOf(2L), meter.snapshot().clipCounts)
    }

    @Test
    fun nanSamplesDoNotPoisonThePeak() {
        val meter = LevelMeter(channels = 1)
        meter.process(floatArrayOf(Float.NaN, 0.3f), 2)

        assertEquals(listOf(0.3f), meter.snapshot().peaks)
    }

    @Test
    fun convertsLinearToDbfs() {
        assertEquals(0f, LevelMeter.toDbfs(1f), 1e-4f)
        assertEquals(-6.0206f, LevelMeter.toDbfs(0.5f), 1e-3f)
        assertEquals(Float.NEGATIVE_INFINITY, LevelMeter.toDbfs(0f), 0f)
    }
}
