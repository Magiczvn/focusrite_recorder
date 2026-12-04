package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.CaptureEncoding
import com.androidrecorder.capture.audio.CaptureEvent
import com.androidrecorder.capture.audio.ChannelLayout
import com.androidrecorder.capture.audio.SourceChoice
import com.androidrecorder.capture.audio.StopReason
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeEndTest {
    private val usb = "Scarlett Solo 4th Gen (type=11 id=42)"
    private val started = CaptureEvent.Started(
        requestedDevice = usb, routedDevice = usb, routedToRequested = true, requestedRate = 48_000,
        requestedSource = SourceChoice.AUTO, requestedEncoding = CaptureEncoding.PCM_16, requestedLayout = ChannelLayout.STEREO,
        sourceUsed = SourceChoice.UNPROCESSED, unprocessedSupported = true, bufferFrames = 3_840,
    )
    private val stopped = CaptureEvent.Stopped(StopReason.REQUESTED, frames = 480_000, durationMs = 10_000, droppedBlocks = 0)
    private val recording = CaptureStatus(
        phase = CapturePhase.STARTING,
        filePaths = listOf("Recordings/UsbCapture/261203-101500-inst.wav", "Recordings/UsbCapture/261203-101500-mic.wav"),
    ).reduce(started)
    private val finished = recording.copy(phase = CapturePhase.STOPPING).reduce(stopped)

    @Test
    fun cleanTakeStoppedHereAsksForANameWithTheSessionTitle() {
        assertEquals(TakeEnd.AskName("261203-101500"), TakeEnd.of(finished, stoppedHere = true))
    }

    @Test
    fun cleanTakeStoppedElsewhereOnlyReportsTheFiles() {
        assertEquals(TakeEnd.Saved(2), TakeEnd.of(finished, stoppedHere = false))
    }

    @Test
    fun aFailedOrUnconfirmedTakeIsNeverOfferedForNaming() {
        val writeError = recording.reduce(CaptureEvent.Stopped(StopReason.WRITE_ERROR, 1, 1, 0, "disk full"))
        assertEquals(TakeEnd.ShowBanners, TakeEnd.of(writeError, stoppedHere = true))
        val detached = recording.reduce(CaptureEvent.RoutingChanged("Built-in mic (type=15 id=7)", false, 100)).reduce(stopped)
        assertEquals(TakeEnd.ShowBanners, TakeEnd.of(detached, stoppedHere = true))
    }

    @Test
    fun aTakeTheSystemSilencedIsNotCleanAndSaysWhen() {
        val silenced = recording.reduce(CaptureEvent.Silenced(true, 96_000))
        assertTrue(silenced.silenced)
        assertEquals(96_000L, silenced.silencedAtFrames)
        val resumed = silenced.reduce(CaptureEvent.Silenced(false, 144_000)).reduce(CaptureEvent.Silenced(true, 200_000))
        assertEquals("the first silencing is kept", 96_000L, resumed.silencedAtFrames)
        val ended = silenced.reduce(CaptureEvent.Silenced(false, 144_000)).copy(phase = CapturePhase.STOPPING).reduce(stopped)
        assertTrue(ended.fileIsFinal)
        assertEquals(TakeEnd.ShowBanners, TakeEnd.of(ended, stoppedHere = true))
        val message = RecorderUiState(status = ended).messages.single { it.isError }
        assertTrue(message.text, message.text.contains("0:02"))
    }

    @Test
    fun silencedFromTheFirstBlockCountsFromZero() {
        val format = CaptureEvent.DeviceFormat(48_000, 2, "PCM_16", emptyList(), silenced = true)
        assertEquals(0L, recording.reduce(format).silencedAtFrames)
        assertEquals(null, recording.reduce(format.copy(silenced = false)).silencedAtFrames)
    }

    @Test
    fun aStuckStopIsShownWhileActive() {
        val stuck = RecorderUiState(status = recording.copy(phase = CapturePhase.STOPPING, stopTimedOut = true))
        assertTrue(stuck.messages.any { it.isError && it.text.startsWith("Stopping is taking too long") })
        assertFalse(RecorderUiState(status = finished).messages.any { it.text.startsWith("Stopping is taking too long") })
    }

    @Test
    fun aSourceFallbackIsReported() {
        val fallback = recording.reduce(started.copy(sourceUsed = SourceChoice.VOICE_RECOGNITION))
        assertTrue(RecorderUiState(status = fallback).messages.any { it.text.contains("refused Unprocessed") })
        assertFalse(RecorderUiState(status = recording).messages.any { it.text.contains("refused") })
    }
}
