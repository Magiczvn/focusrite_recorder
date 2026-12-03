package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.CaptureEvent
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.audio.SourceChoice
import com.androidrecorder.capture.audio.StopReason
import com.androidrecorder.capture.audio.UsbInputDevice
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureStatus
import com.androidrecorder.capture.service.StopCause
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecorderUiStateTest {
    private val scarlett = UsbInputDevice(id = 7, name = "Scarlett Solo 4th Gen", sampleRates = emptyList(), channelCounts = emptyList(), encodings = emptyList())
    private val ready = RecorderUiState(permissions = PermissionState(recordAudio = true, notifications = true), serviceBound = true, input = scarlett)
    private val stoppedOk = CaptureEvent.Stopped(StopReason.REQUESTED, 96_000, 2_000, 0, null)

    @Test
    fun recordNeedsPermissionServiceAndInput() {
        assertTrue(ready.canRecord)
        assertFalse(ready.copy(input = null).canRecord)
        assertFalse(ready.copy(serviceBound = false).canRecord)
        assertFalse(ready.copy(permissions = PermissionState()).canRecord)
        assertFalse(ready.copy(status = CaptureStatus(phase = CapturePhase.RECORDING)).canRecord)
    }

    @Test
    fun elapsedTimeComesFromFramesWritten() {
        assertEquals(90_500L, ready.copy(framesWritten = 48_000L * 90 + 24_000).elapsedMs)
        assertEquals("0:01:30", formatElapsed(90_500))
        assertEquals("2:00:00", formatElapsed(7_200_000))
    }

    @Test
    fun missingInputIsExplained() {
        assertEquals("Connect the USB audio interface to record.", ready.copy(input = null).messages.single().text)
    }

    @Test
    fun aCleanStopReportsTheSavedFiles() {
        val status = CaptureStatus(phase = CapturePhase.FINISHED, filePaths = listOf("a-mic.wav", "a-inst.wav"), stopped = stoppedOk)
        val message = ready.copy(status = status).messages.single()
        assertEquals("Saved 2 files in Recordings/UsbCapture.", message.text)
        assertFalse(message.isError)
    }

    @Test
    fun unpluggingExplainsTheStopAndThatOnlyUsbAudioWasKept() {
        val status = CaptureStatus(
            phase = CapturePhase.FINISHED,
            filePaths = listOf("a.wav"),
            routedDevice = "SM-S908E (type=15 id=22)",
            routedToRequested = false,
            stopCause = StopCause.ROUTE_MISMATCH,
            stopped = stoppedOk,
        )
        val message = ready.copy(status = status).messages.first()
        assertTrue(message.isError)
        assertEquals(
            "Recording stopped: the audio moved away from the USB interface (to SM-S908E (type=15 id=22)); " +
                "audio from that input was not recorded. Saved 1 file in Recordings/UsbCapture.",
            message.text,
        )
    }

    @Test
    fun aWriterFailureIsAnIncompleteRecording() {
        val status = CaptureStatus(phase = CapturePhase.FINISHED, stopped = stoppedOk.copy(writerFailure = "a.wav: No space left on device"))
        val message = ready.copy(status = status).messages.single()
        assertTrue(message.isError)
        assertEquals("The recording may be incomplete: a.wav: No space left on device.", message.text)
    }

    @Test
    fun droppedBlocksAreReported() {
        assertTrue(ready.copy(droppedBlocks = 3).messages.any { it.isError && it.text.startsWith("3 audio blocks") })
        assertNull(ready.messages.firstOrNull())
    }

    @Test
    fun settingsMapToTheFixedRecorderFormat() {
        val config = RecorderSettings(OutputMode.SPLIT, 60).toCaptureConfig()
        assertEquals(48_000, config.sampleRate)
        assertEquals(SourceChoice.AUTO, config.source)
        assertEquals(OutputMode.SPLIT, config.output)
        assertEquals(60, config.partMinutes)
    }

    @Test
    fun storedSettingsDecodeAndFallBackToDefaults() {
        assertEquals(RecorderSettings(OutputMode.BOTH, 120), RecorderSettings.decode("BOTH", 120))
        assertEquals(RecorderSettings(), RecorderSettings.decode(null, 0))
        assertEquals(RecorderSettings(), RecorderSettings.decode("MONO", 45))
    }
}
