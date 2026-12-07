package com.androidrecorder.capture.service

import com.androidrecorder.capture.audio.CaptureEvent
import com.androidrecorder.capture.audio.StopReason
import com.androidrecorder.capture.storage.TakeName

enum class CapturePhase { IDLE, STARTING, RECORDING, STOPPING, FINISHED, FAILED }

/** Why the service asked the engine to stop. Null when the engine ended on its own (see [CaptureStatus.error]). */
enum class StopCause { USER, TIME_LIMIT, DEVICE_DETACHED, ROUTE_MISMATCH }

/**
 * What the service knows about the current or last capture. Requested values live in [started];
 * device-side values live in [deviceFormat] and stay null until the platform reports them.
 * [stopCause], [error] and [warning] are separate so one cannot overwrite another.
 */
data class CaptureStatus(
    val phase: CapturePhase = CapturePhase.IDLE,
    /** Every file of the session, in [com.androidrecorder.capture.audio.OutputMode] order. */
    val filePaths: List<String> = emptyList(),
    val started: CaptureEvent.Started? = null,
    val deviceFormat: CaptureEvent.DeviceFormat? = null,
    val deviceFormatUnavailable: Boolean = false,
    val routedDevice: String? = null,
    val routedToRequested: Boolean? = null,
    val stopCause: StopCause? = null,
    /** A stop was requested but the capture thread has not confirmed it; the file is not final. */
    val stopTimedOut: Boolean = false,
    val stopped: CaptureEvent.Stopped? = null,
    val error: String? = null,
    val warning: String? = null,
    /** The platform is delivering zeros to this capture right now. */
    val silenced: Boolean = false,
    /** Frames written when the platform first silenced this capture; the take holds silence from there. */
    val silencedAtFrames: Long? = null,
    /** The take this status belongs to; null for a capture that failed before it started. */
    val take: TakeName? = null,
    /** The capture clock once audio flows: when a frame of this capture was captured, on BOOTTIME. */
    val audioClock: CaptureEvent.AudioClock? = null,
) {
    val isActive: Boolean
        get() = phase == CapturePhase.STARTING || phase == CapturePhase.RECORDING || phase == CapturePhase.STOPPING

    /** Every WAV of the session is complete: the thread confirmed the stop and nothing failed writing or finalising any file. */
    val fileIsFinal: Boolean
        get() = phase == CapturePhase.FINISHED && !stopTimedOut &&
            stopped?.reason != StopReason.WRITE_ERROR && stopped?.writerFailure == null

    private val isCapturing: Boolean
        get() = phase == CapturePhase.STARTING || phase == CapturePhase.RECORDING

    /** Events that arrive after the capture ended, other than [CaptureEvent.Stopped], are ignored. */
    fun reduce(event: CaptureEvent): CaptureStatus = when (event) {
        is CaptureEvent.Stopped -> copy(phase = CapturePhase.FINISHED, stopped = event, stopTimedOut = false)
        else -> if (isActive) reduceActive(event) else this
    }

    private fun reduceActive(event: CaptureEvent): CaptureStatus = when (event) {
        is CaptureEvent.Started -> copy(
            // A stop requested before the engine reported in must not be undone.
            phase = if (phase == CapturePhase.STARTING) CapturePhase.RECORDING else phase,
            started = event,
            routedDevice = event.routedDevice,
            routedToRequested = event.routedToRequested,
            warning = routeWarning(event.routedDevice, event.routedToRequested),
        )
        is CaptureEvent.DeviceFormat -> copy(deviceFormat = event, deviceFormatUnavailable = false).silencedAt(event.silenced, 0)
        is CaptureEvent.Silenced -> silencedAt(event.silenced, event.framesWritten)
        CaptureEvent.DeviceFormatUnavailable -> copy(deviceFormatUnavailable = true)
        is CaptureEvent.AudioClock -> if (event.at == CaptureEvent.AudioClock.START) copy(audioClock = event) else this
        is CaptureEvent.RoutingChanged -> if (!isCapturing) this else copy(
            routedDevice = event.routedDevice,
            routedToRequested = event.matchesRequested,
            warning = routeWarning(event.routedDevice, event.matchesRequested),
        )
        CaptureEvent.DeviceLost -> copy(error = "the input device stopped responding")
        is CaptureEvent.ReadError -> copy(error = "audio read failed with code ${event.code}")
        is CaptureEvent.WriteError -> copy(error = "file write failed: ${event.message}")
        is CaptureEvent.Stopped -> this
    }

    private fun silencedAt(now: Boolean, frames: Long): CaptureStatus =
        copy(silenced = now, silencedAtFrames = silencedAtFrames ?: frames.takeIf { now })

    /**
     * A capture must never continue from another known input, so that returns ROUTE_MISMATCH.
     * An unknown (null) route is only a warning: it may be the platform not having settled yet.
     */
    fun stopCauseFor(event: CaptureEvent): StopCause? {
        if (!isCapturing) return null
        val (routed, matches) = when (event) {
            is CaptureEvent.Started -> event.routedDevice to event.routedToRequested
            is CaptureEvent.RoutingChanged -> event.routedDevice to event.matchesRequested
            else -> return null
        }
        return if (!matches && routed != null) StopCause.ROUTE_MISMATCH else null
    }

    companion object {
        const val UNKNOWN_ROUTE_WARNING = "the active input route is unknown; confirm it with dumpsys"

        private fun routeWarning(routedDevice: String?, matchesRequested: Boolean): String? =
            if (!matchesRequested && routedDevice == null) UNKNOWN_ROUTE_WARNING else null
    }
}

/** Live values polled while recording. [peaks] are linear and cover the last polling interval. */
data class CaptureMetrics(
    val peaks: List<Float> = emptyList(),
    val clipCounts: List<Long> = emptyList(),
    val framesWritten: Long = 0,
    val droppedBlocks: Long = 0,
)
