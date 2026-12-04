package com.androidrecorder.capture.ui

import com.androidrecorder.capture.storage.AudioTakeShaper.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeShapeNoticeTest {
    @Test
    fun nothingDoneSaysNothing() {
        assertNull(takeShapeNotice(Outcome(null, emptyList(), failed = false)))
    }

    @Test
    fun monoAndGainShareOneToast() {
        assertEquals(
            "Input 1 was empty: saved as mono (Input 2). Normalized +22.7 dB." to false,
            takeShapeNotice(Outcome(1, listOf(22.7), failed = false)),
        )
    }

    @Test
    fun severalTracksShowTheLargestGain() {
        assertEquals("Normalized each input (up to +12.0 dB)." to false, takeShapeNotice(Outcome(null, listOf(4.0, 12.0), failed = false)))
    }

    @Test
    fun aFailureIsAnErrorThatKeepsWhatWasDone() {
        val (text, isError) = takeShapeNotice(Outcome(null, listOf(6.0), failed = true))!!
        assertTrue(isError)
        assertTrue(text.endsWith("Normalized +6.0 dB."))
    }
}
