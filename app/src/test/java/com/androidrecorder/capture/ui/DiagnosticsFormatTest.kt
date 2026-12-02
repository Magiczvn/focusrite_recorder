package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.CaptureEvent
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticsFormatTest {

    @Test
    fun formatsPeakLevels() {
        assertEquals("0.0 dBFS", DiagnosticsFormat.dbfs(1f))
        assertEquals("-6.0 dBFS", DiagnosticsFormat.dbfs(0.5f))
        assertEquals("-inf dBFS", DiagnosticsFormat.dbfs(0f))
    }

    @Test
    fun formatsSampleRates() {
        assertEquals("48 kHz", DiagnosticsFormat.rate(48_000))
        assertEquals("44.1 kHz", DiagnosticsFormat.rate(44_100))
        assertEquals("not declared", DiagnosticsFormat.rates(emptyList()))
        assertEquals("44.1 kHz, 192 kHz", DiagnosticsFormat.rates(listOf(44_100, 192_000)))
    }

    @Test
    fun formatsElapsedTimeFromFrames() {
        assertEquals("0:00.0", DiagnosticsFormat.duration(0, 48_000))
        assertEquals("0:10.5", DiagnosticsFormat.duration(504_000, 48_000))
        assertEquals("61:01.0", DiagnosticsFormat.duration(3_661L * 96_000, 96_000))
        assertEquals("0:00.9", DiagnosticsFormat.duration(47_999, 48_000))
        assertEquals("-", DiagnosticsFormat.duration(100, 0))
    }

    @Test
    fun deviceFormatNeverFallsBackToRequestedValues() {
        assertEquals("-", DiagnosticsFormat.deviceFormat(CaptureStatus()))
        assertEquals(
            "waiting for the first audio block",
            DiagnosticsFormat.deviceFormat(CaptureStatus(phase = CapturePhase.RECORDING)),
        )
        assertEquals(
            "not reported by the platform; use dumpsys",
            DiagnosticsFormat.deviceFormat(CaptureStatus(phase = CapturePhase.RECORDING, deviceFormatUnavailable = true)),
        )
        val reported = CaptureEvent.DeviceFormat(48_000, 2, "PCM_16BIT", emptyList(), silenced = false)
        assertEquals("48 kHz, 2 ch, PCM_16BIT", DiagnosticsFormat.deviceFormat(CaptureStatus(deviceFormat = reported)))
    }

    @Test
    fun labelsTheScarlettInputs() {
        assertEquals("Ch1 (mic)", DiagnosticsFormat.channelLabel(0))
        assertEquals("Ch2 (inst)", DiagnosticsFormat.channelLabel(1))
        assertEquals("Ch3", DiagnosticsFormat.channelLabel(2))
    }
}
