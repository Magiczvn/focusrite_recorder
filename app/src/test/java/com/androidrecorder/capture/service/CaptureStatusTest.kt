package com.androidrecorder.capture.service

import com.androidrecorder.capture.audio.CaptureEncoding
import com.androidrecorder.capture.audio.CaptureEvent
import com.androidrecorder.capture.audio.ChannelLayout
import com.androidrecorder.capture.audio.SourceChoice
import com.androidrecorder.capture.audio.StopReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureStatusTest {
    private val usb = "Scarlett Solo 4th Gen (type=11 id=42)"
    private val builtIn = "Built-in mic (type=15 id=7)"
    private val started = CaptureEvent.Started(
        requestedDevice = usb,
        routedDevice = usb,
        routedToRequested = true,
        requestedRate = 48_000,
        requestedSource = SourceChoice.AUTO,
        requestedEncoding = CaptureEncoding.FLOAT,
        requestedLayout = ChannelLayout.STEREO,
        sourceUsed = SourceChoice.UNPROCESSED,
        unprocessedSupported = true,
        bufferFrames = 3_840,
    )
    private val stopped = CaptureEvent.Stopped(StopReason.REQUESTED, frames = 480_000, durationMs = 10_000, droppedBlocks = 0)
    private val starting = CaptureStatus(phase = CapturePhase.STARTING)
    private val recording = starting.reduce(started)

    @Test
    fun startedMovesStartingToRecordingAndRecordsRouting() {
        assertEquals(CapturePhase.RECORDING, recording.phase)
        assertEquals(started, recording.started)
        assertEquals(true, recording.routedToRequested)
        assertNull(recording.warning)
    }

    @Test
    fun startedDoesNotUndoAStopRequestedWhileStarting() {
        val status = CaptureStatus(phase = CapturePhase.STOPPING, stopCause = StopCause.USER).reduce(started)

        assertEquals(CapturePhase.STOPPING, status.phase)
        assertEquals(started, status.started)
    }

    @Test
    fun deviceFormatStaysUnknownUntilThePlatformReportsIt() {
        assertNull(recording.deviceFormat)
        assertFalse(recording.deviceFormatUnavailable)

        val format = CaptureEvent.DeviceFormat(48_000, 2, "PCM_16BIT", emptyList(), silenced = false)
        val unavailable = recording.reduce(CaptureEvent.DeviceFormatUnavailable)
        assertTrue(unavailable.deviceFormatUnavailable)
        assertEquals(format, unavailable.reduce(format).deviceFormat)
        assertFalse(unavailable.reduce(format).deviceFormatUnavailable)
    }

    @Test
    fun routeToAnotherKnownDeviceIsAStopCause() {
        val change = CaptureEvent.RoutingChanged(builtIn, matchesRequested = false, framesWritten = 100)
        val status = recording.reduce(change)

        assertEquals(false, status.routedToRequested)
        assertEquals(builtIn, status.routedDevice)
        assertEquals(StopCause.ROUTE_MISMATCH, status.stopCauseFor(change))
        assertEquals(StopCause.ROUTE_MISMATCH, starting.stopCauseFor(started.copy(routedDevice = builtIn, routedToRequested = false)))
    }

    @Test
    fun unknownRouteOnlyWarnsAndTheWarningClearsWhenRoutingMatches() {
        val unknown = CaptureEvent.RoutingChanged(null, matchesRequested = false, framesWritten = 100)
        val warned = recording.reduce(unknown)

        assertEquals(CaptureStatus.UNKNOWN_ROUTE_WARNING, warned.warning)
        assertNull(warned.stopCauseFor(unknown))

        val back = warned.reduce(CaptureEvent.RoutingChanged(usb, matchesRequested = true, framesWritten = 200))
        assertNull(back.warning)
        assertEquals(true, back.routedToRequested)
    }

    @Test
    fun routingEventsAfterAStopRequestChangeNothing() {
        val stopping = recording.copy(phase = CapturePhase.STOPPING, stopCause = StopCause.DEVICE_DETACHED)
        val late = CaptureEvent.RoutingChanged(null, matchesRequested = false, framesWritten = 300)

        assertEquals(stopping, stopping.reduce(late))
        assertNull(stopping.stopCauseFor(late))
    }

    @Test
    fun eventsAfterTheCaptureEndedAreIgnored() {
        val finished = recording.reduce(stopped)
        val late = CaptureEvent.RoutingChanged(builtIn, matchesRequested = false, framesWritten = 480_000)

        assertEquals(finished, finished.reduce(late))
        assertEquals(finished, finished.reduce(started))
        assertEquals(finished, finished.reduce(CaptureEvent.ReadError(-3)))
        assertNull(finished.stopCauseFor(late))
    }

    @Test
    fun stoppedFinishesFromAnyActivePhaseAndKeepsCauseAndError() {
        val afterError = recording.reduce(CaptureEvent.WriteError("disk full")).reduce(stopped)
        assertEquals(CapturePhase.FINISHED, afterError.phase)
        assertEquals("file write failed: disk full", afterError.error)
        assertNull(afterError.stopCause)

        val afterDetach = recording.copy(phase = CapturePhase.STOPPING, stopCause = StopCause.DEVICE_DETACHED).reduce(stopped)
        assertEquals(StopCause.DEVICE_DETACHED, afterDetach.stopCause)
        assertEquals(stopped, afterDetach.stopped)
        assertFalse(afterDetach.isActive)
    }

    @Test
    fun stoppedClearsAStopTimeoutBecauseTheFileIsNowFinal() {
        val timedOut = recording.copy(phase = CapturePhase.STOPPING, stopCause = StopCause.USER, stopTimedOut = true)

        assertFalse(timedOut.reduce(stopped).stopTimedOut)
        assertEquals(CapturePhase.FINISHED, timedOut.reduce(stopped).phase)
    }

    @Test
    fun fileIsFinalOnlyAfterAConfirmedStopWithNoWriteFailure() {
        assertFalse(recording.fileIsFinal)
        assertTrue(recording.reduce(stopped).fileIsFinal)

        val writeError = recording.reduce(stopped.copy(reason = StopReason.WRITE_ERROR))
        assertFalse(writeError.fileIsFinal)

        val headerFailed = recording.reduce(stopped.copy(writerFailure = "No space left on device"))
        assertFalse(headerFailed.fileIsFinal)

        val stillTimedOut = recording.reduce(stopped).copy(stopTimedOut = true)
        assertFalse(stillTimedOut.fileIsFinal)
    }

    @Test
    fun errorsAreRecordedWithoutEndingTheCaptureEarly() {
        assertEquals("audio read failed with code -3", recording.reduce(CaptureEvent.ReadError(-3)).error)
        assertEquals("the input device stopped responding", recording.reduce(CaptureEvent.DeviceLost).error)
        assertEquals(CapturePhase.RECORDING, recording.reduce(CaptureEvent.DeviceLost).phase)
    }

    @Test
    fun onlyStartingRecordingAndStoppingAreActive() {
        val active = CapturePhase.entries.filter { CaptureStatus(phase = it).isActive }

        assertEquals(listOf(CapturePhase.STARTING, CapturePhase.RECORDING, CapturePhase.STOPPING), active)
    }
}
