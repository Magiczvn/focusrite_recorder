package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureStatus
import com.androidrecorder.capture.video.TakeTimeline
import java.util.Locale

/** Only the reason: the Record tab's sentences name the audio folder and would contradict the take's toast. */
internal fun videoTakeAudioProblem(status: CaptureStatus): String? = when {
    status.phase == CapturePhase.FAILED -> "the audio could not start (${status.error ?: "unknown error"})"
    else -> RecorderUiState(status = status).stopReason()
        ?: "the sound file may be incomplete".takeIf { !status.fileIsFinal }
        ?: "Android silenced the input during the take".takeIf { status.silencedAtFrames != null }
}

/**
 * Audio frames of the take's WAV before its first video frame, from the capture clock in [status] and
 * the encoder's [frame0Ns]; null (take not synced) when either is missing. Logged as `av_clock`.
 */
internal fun audioLeadFrames(status: CaptureStatus?, frame0Ns: Long?): Long? {
    val clock = status?.audioClock?.takeIf { it.isValid }
    val rate = status?.started?.requestedRate ?: 0
    val lead = if (clock != null && frame0Ns != null) TakeTimeline.audioLeadFrames(clock.framePosition, clock.nanoTime, rate, frame0Ns) else null
    CaptureLog.line(
        "av_clock",
        "take" to status?.take?.session,
        "audioClockStatus" to status?.audioClock?.status,
        "audioFramePosition" to clock?.framePosition,
        "audioNanoTime" to clock?.nanoTime,
        "videoFrame0Ns" to frame0Ns,
        "rate" to rate,
        "leadFrames" to lead,
        "leadMs" to lead?.let { String.format(Locale.ROOT, "%.2f", TakeTimeline.framesToMs(it, rate)) },
    )
    return lead
}
