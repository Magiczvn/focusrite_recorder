package com.androidrecorder.capture.audio

import android.util.Log

/**
 * Structured logcat lines under [TAG]: `event key=value ...`, one per event, never per audio block.
 * Read with `adb logcat -s UsbCapture:*`.
 */
object CaptureLog {
    const val TAG = "UsbCapture"

    fun event(event: CaptureEvent) {
        Log.i(TAG, format(event))
    }

    fun line(name: String, vararg fields: Pair<String, Any?>) {
        Log.i(TAG, format(name, *fields))
    }

    fun format(event: CaptureEvent): String = when (event) {
        is CaptureEvent.Started -> format(
            "capture_started",
            "requestedDevice" to event.requestedDevice,
            "routedDevice" to event.routedDevice,
            "routedToRequested" to event.routedToRequested,
            "requestedRate" to event.requestedRate,
            "requestedSource" to event.requestedSource,
            "requestedEncoding" to event.requestedEncoding,
            "requestedLayout" to event.requestedLayout,
            "sourceUsed" to event.sourceUsed,
            "unprocessedSupported" to event.unprocessedSupported,
            "bufferFrames" to event.bufferFrames,
        )
        is CaptureEvent.DeviceFormat -> format(
            "device_format",
            "sampleRate" to event.sampleRate,
            "channels" to event.channelCount,
            "encoding" to event.encoding,
            "effects" to event.effects,
            "silenced" to event.silenced,
        )
        CaptureEvent.DeviceFormatUnavailable -> format("device_format_unavailable")
        is CaptureEvent.RoutingChanged -> format(
            "routing_changed",
            "routedDevice" to event.routedDevice,
            "matchesRequested" to event.matchesRequested,
            "framesWritten" to event.framesWritten,
        )
        is CaptureEvent.Silenced -> format("client_silenced", "silenced" to event.silenced, "framesWritten" to event.framesWritten)
        is CaptureEvent.AudioClock -> format("audio_clock", "at" to event.at, "status" to event.status, "framePosition" to event.framePosition, "nanoTime" to event.nanoTime, "framesWritten" to event.framesWritten)
        CaptureEvent.DeviceLost -> format("device_lost")
        is CaptureEvent.ReadError -> format("read_error", "code" to event.code)
        is CaptureEvent.WriteError -> format("write_error", "message" to event.message)
        is CaptureEvent.Stopped -> format(
            "capture_stopped",
            "reason" to event.reason,
            "frames" to event.frames,
            "durationMs" to event.durationMs,
            "droppedBlocks" to event.droppedBlocks,
            "writerFailure" to event.writerFailure,
        )
    }

    fun format(name: String, vararg fields: Pair<String, Any?>): String = buildString {
        append(name)
        for ((key, value) in fields) append(' ').append(key).append('=').append(render(value))
    }

    private fun render(value: Any?): String = when (value) {
        null -> "null"
        is String -> quote(value)
        is List<*> -> value.joinToString(",", "[", "]") { if (it is String) quote(it) else it.toString() }
        else -> value.toString()
    }

    /** Keeps each line parseable: no raw quotes or line breaks inside a value. */
    private fun quote(text: String): String =
        "\"" + text.replace('"', '\'').replace('\n', ' ').replace('\r', ' ') + "\""
}
