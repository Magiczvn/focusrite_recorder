package com.androidrecorder.capture.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TakeTimelineTest {
    private val rate = 48_000

    @Test
    fun soundThatStartedBeforeThePictureIsSkipped() {
        // Frame 1920 at 1.040 s, so frame 0 at 1.000 s; first video frame at 1.300 s: 300 ms of sound comes first.
        val lead = TakeTimeline.audioLeadFrames(1920, 1_040_000_000L, rate, 1_300_000_000L)
        assertEquals(14_400L, lead)
    }

    @Test
    fun soundThatStartedAfterThePictureGivesANegativeLead() {
        val lead = TakeTimeline.audioLeadFrames(1920, 1_040_000_000L, rate, 900_000_000L)
        assertEquals(-4_800L, lead)
    }

    @Test
    fun valuesFromTheS22SpikeGiveTheMeasuredOffset() {
        // Take 261204-093818: audio frame 1920 at 140607.831421980 s, video frame 0 (j7) at 140607.482727 s.
        val lead = TakeTimeline.audioLeadFrames(1920, 140_607_831_421_980L, rate, 140_607_482_726_943L)
        assertEquals(-308.7, TakeTimeline.framesToMs(lead!!, rate), 0.05)
    }

    @Test
    fun implausibleOrMissingTimesGiveNoAlignment() {
        assertNull(TakeTimeline.audioLeadFrames(1920, 1_040_000_000L, rate, 20_000_000_000L))
        assertNull(TakeTimeline.audioLeadFrames(1920, 0L, rate, 1_300_000_000L))
        assertNull(TakeTimeline.audioLeadFrames(1920, 1_040_000_000L, 0, 1_300_000_000L))
        assertNull(TakeTimeline.audioLeadFrames(-1, 1_040_000_000L, rate, 1_300_000_000L))
    }
}
