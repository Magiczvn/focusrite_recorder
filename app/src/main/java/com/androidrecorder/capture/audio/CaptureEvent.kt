package com.androidrecorder.capture.audio

enum class StopReason { REQUESTED, DEVICE_LOST, READ_ERROR, WRITE_ERROR }

/** Emitted by [UsbCaptureEngine]. Delivered on the capture thread or the main thread; handlers must not block. */
sealed interface CaptureEvent {

    /** Only what was requested and what was chosen. Device-side values arrive in [DeviceFormat]. */
    data class Started(
        val requestedDevice: String,
        val routedDevice: String?,
        val routedToRequested: Boolean,
        val requestedRate: Int,
        val requestedSource: SourceChoice,
        val requestedEncoding: CaptureEncoding,
        val requestedLayout: ChannelLayout,
        val sourceUsed: SourceChoice,
        val unprocessedSupported: Boolean,
        val bufferFrames: Int,
    ) : CaptureEvent

    /**
     * The format the platform reports for the input device side of this recording, which can
     * differ from the float format the app reads. Sent once, after the first block.
     */
    data class DeviceFormat(
        val sampleRate: Int,
        val channelCount: Int,
        val encoding: String,
        val effects: List<String>,
        val silenced: Boolean,
    ) : CaptureEvent

    /** The platform returned no active recording configuration; use dumpsys instead. */
    data object DeviceFormatUnavailable : CaptureEvent

    /** Sent on every routing change. [matchesRequested] false means audio comes from another device. */
    data class RoutingChanged(
        val routedDevice: String?,
        val matchesRequested: Boolean,
        val framesWritten: Long,
    ) : CaptureEvent

    /**
     * The platform started or stopped silencing this client (a call, or another app with priority took
     * the input). While silenced, reads still succeed and deliver zeros. [framesWritten] dates the change.
     */
    data class Silenced(val silenced: Boolean, val framesWritten: Long) : CaptureEvent

    /**
     * One point of the capture clock: frame [framePosition] of this recording was captured at
     * [nanoTime] on the BOOTTIME clock (`AudioRecord.getTimestamp`). [status] is the call's result;
     * the other values mean nothing unless it is 0 (SUCCESS). [at] is "start" or "end".
     */
    data class AudioClock(val at: String, val status: Int, val framePosition: Long, val nanoTime: Long, val framesWritten: Long) : CaptureEvent {
        val isValid: Boolean get() = status == 0

        companion object {
            const val START = "start"
            const val END = "end"
        }
    }

    data object DeviceLost : CaptureEvent

    data class ReadError(val code: Int) : CaptureEvent

    data class WriteError(val message: String) : CaptureEvent

    /** [writerFailure] is set when the file could not be completely written or finalised. */
    data class Stopped(
        val reason: StopReason,
        val frames: Long,
        val durationMs: Long,
        val droppedBlocks: Long,
        val writerFailure: String? = null,
    ) : CaptureEvent
}
