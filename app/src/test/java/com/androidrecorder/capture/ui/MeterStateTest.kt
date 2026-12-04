package com.androidrecorder.capture.ui

import com.androidrecorder.capture.service.CaptureMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterStateTest {
    private fun metrics(vararg peaks: Float, clips: List<Long> = List(peaks.size) { 0L }) =
        CaptureMetrics(peaks = peaks.toList(), clipCounts = clips)

    @Test
    fun levelIsThePeakInDbfsClampedToTheMeterRange() {
        val state = MeterState().update(metrics(0.5f, 0f), nowMs = 1_000)
        assertEquals(-6.02f, state.channels[0].levelDb, 0.01f)
        assertEquals(MeterState.FLOOR_DB, state.channels[1].levelDb, 0f)
    }

    @Test
    fun levelFallsAtTheFallRateInsteadOfDroppingAtOnce() {
        val state = MeterState()
            .update(metrics(1f, 0f), nowMs = 1_000)
            .update(metrics(0f, 0f), nowMs = 1_100)
        assertEquals(-MeterState.FALL_DB_PER_S * 0.1f, state.channels[0].levelDb, 0.001f)
    }

    @Test
    fun peakHoldLastsTwoSecondsThenFollowsTheSignal() {
        var state = MeterState().update(metrics(0.5f, 0f), nowMs = 1_000)
        state = state.update(metrics(0.1f, 0f), nowMs = 2_900)
        assertEquals(-6.02f, state.channels[0].holdDb, 0.01f)
        state = state.update(metrics(0.1f, 0f), nowMs = 3_000)
        assertEquals(-20f, state.channels[0].holdDb, 0.01f)
    }

    @Test
    fun aHigherPeakReplacesTheHoldImmediately() {
        val state = MeterState()
            .update(metrics(0.1f, 0f), nowMs = 1_000)
            .update(metrics(0.5f, 0f), nowMs = 1_100)
        assertEquals(-6.02f, state.channels[0].holdDb, 0.01f)
    }

    @Test
    fun clipLatchesUntilClearedAndOnlyOnTheChannelThatClipped() {
        var state = MeterState().update(metrics(1f, 0.1f, clips = listOf(1, 0)), nowMs = 1_000)
        state = state.update(metrics(0.1f, 0.1f, clips = listOf(1, 0)), nowMs = 5_000)
        assertTrue(state.channels[0].clipLatched)
        assertFalse(state.channels[1].clipLatched)

        state = state.clearClip(0)
        assertFalse(state.channels[0].clipLatched)
        state = state.update(metrics(0.1f, 0.1f, clips = listOf(1, 0)), nowMs = 5_100)
        assertFalse("an unchanged count is not a new clip", state.channels[0].clipLatched)
        state = state.update(metrics(1f, 0.1f, clips = listOf(2, 0)), nowMs = 5_200)
        assertTrue(state.channels[0].clipLatched)
    }

    @Test
    fun idleDropsLevelsButKeepsALatchedClip() {
        val state = MeterState().update(metrics(1f, 0.5f, clips = listOf(3, 0)), nowMs = 1_000).idle()
        assertEquals(MeterState.FLOOR_DB, state.channels[0].levelDb, 0f)
        assertEquals(MeterState.FLOOR_DB, state.channels[1].holdDb, 0f)
        assertTrue(state.channels[0].clipLatched)
    }

    @Test
    fun gainHintFollowsTheTargetBand() {
        assertEquals(GainHint.SILENT, gainHint(ChannelMeter()))
        assertEquals(GainHint.QUIET, gainHint(ChannelMeter(holdDb = -54.5f)))
        assertEquals(GainHint.QUIET, gainHint(ChannelMeter(holdDb = -45f)))
        assertEquals(GainHint.LOW, gainHint(ChannelMeter(holdDb = -44.9f)))
        assertEquals(GainHint.LOW, gainHint(ChannelMeter(holdDb = -30f)))
        assertEquals(GainHint.GOOD, gainHint(ChannelMeter(holdDb = -12f)))
        assertEquals(GainHint.GOOD, gainHint(ChannelMeter(holdDb = -6f)))
        assertEquals(GainHint.HOT, gainHint(ChannelMeter(holdDb = -3f)))
        assertEquals(GainHint.CLIPPED, gainHint(ChannelMeter(holdDb = -20f, clipLatched = true)))
    }
}
