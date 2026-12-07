package com.androidrecorder.capture.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureLogTest {

    @Test
    fun startedLineCarriesRequestedAndChosenValues() {
        val line = CaptureLog.format(
            CaptureEvent.Started(
                requestedDevice = "Scarlett Solo 4th Gen (type=11 id=42)",
                routedDevice = null,
                routedToRequested = false,
                requestedRate = 96_000,
                requestedSource = SourceChoice.AUTO,
                requestedEncoding = CaptureEncoding.PCM_32,
                requestedLayout = ChannelLayout.INDEX,
                sourceUsed = SourceChoice.VOICE_RECOGNITION,
                unprocessedSupported = false,
                bufferFrames = 7_680,
            ),
        )

        assertEquals(
            "capture_started requestedDevice=\"Scarlett Solo 4th Gen (type=11 id=42)\" routedDevice=null " +
                "routedToRequested=false requestedRate=96000 requestedSource=AUTO requestedEncoding=PCM_32 requestedLayout=INDEX sourceUsed=VOICE_RECOGNITION " +
                "unprocessedSupported=false bufferFrames=7680",
            line,
        )
    }

    @Test
    fun deviceFormatLineListsEffects() {
        val line = CaptureLog.format(
            CaptureEvent.DeviceFormat(48_000, 2, "PCM_16BIT", listOf("Noise Suppression", "AGC"), silenced = false),
        )

        assertEquals(
            "device_format sampleRate=48000 channels=2 encoding=\"PCM_16BIT\" effects=[\"Noise Suppression\",\"AGC\"] silenced=false",
            line,
        )
    }

    @Test
    fun remainingEventsHaveStableNames() {
        assertEquals("device_format_unavailable", CaptureLog.format(CaptureEvent.DeviceFormatUnavailable))
        assertEquals("device_lost", CaptureLog.format(CaptureEvent.DeviceLost))
        assertEquals("read_error code=-6", CaptureLog.format(CaptureEvent.ReadError(-6)))
        assertEquals(
            "routing_changed routedDevice=\"Built-in mic (type=15 id=7)\" matchesRequested=false framesWritten=4800",
            CaptureLog.format(CaptureEvent.RoutingChanged("Built-in mic (type=15 id=7)", false, 4_800)),
        )
        assertEquals(
            "capture_stopped reason=DEVICE_LOST frames=480000 durationMs=10000 droppedBlocks=2 writerFailure=null",
            CaptureLog.format(CaptureEvent.Stopped(StopReason.DEVICE_LOST, 480_000, 10_000, 2)),
        )
    }

    @Test
    fun valuesCannotBreakTheLineFormat() {
        val line = CaptureLog.format(CaptureEvent.WriteError("disk \"full\"\r\nretry"))

        assertEquals("write_error message=\"disk 'full'  retry\"", line)
    }

    @Test
    fun adHocLinesRenderNullsEnumsAndMixedLists() {
        val line = CaptureLog.format("stop_requested", "cause" to StopReason.DEVICE_LOST, "note" to null, "ids" to listOf(1, "a", null))

        assertEquals("stop_requested cause=DEVICE_LOST note=null ids=[1,\"a\",null]", line)
    }
}
