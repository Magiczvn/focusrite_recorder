package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.LevelMeter
import com.androidrecorder.capture.service.CaptureStatus
import java.util.Locale

/** Text for the diagnostics screen. Pure, so it is unit-tested on the JVM. */
object DiagnosticsFormat {

    fun dbfs(linear: Float): String =
        if (linear <= 0f) "-inf dBFS" else String.format(Locale.US, "%.1f dBFS", LevelMeter.toDbfs(linear))

    fun rate(hz: Int): String =
        if (hz % 1_000 == 0) "${hz / 1_000} kHz" else String.format(Locale.US, "%.1f kHz", hz / 1_000.0)

    fun rates(rates: List<Int>): String = if (rates.isEmpty()) "not declared" else rates.joinToString { rate(it) }

    fun duration(frames: Long, sampleRate: Int): String {
        if (sampleRate <= 0) return "-"
        val tenths = frames * 10 / sampleRate
        return String.format(Locale.US, "%d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10)
    }

    /** Device-side format as the platform reports it. Never falls back to the requested values. */
    fun deviceFormat(status: CaptureStatus): String {
        val format = status.deviceFormat
        return when {
            format != null -> "${rate(format.sampleRate)}, ${format.channelCount} ch, ${format.encoding}"
            status.deviceFormatUnavailable -> "not reported by the platform; use dumpsys"
            status.isActive -> "waiting for the first audio block"
            else -> "-"
        }
    }

    fun channelLabel(index: Int): String = when (index) {
        0 -> "Ch1 (mic)"
        1 -> "Ch2 (inst)"
        else -> "Ch${index + 1}"
    }
}
