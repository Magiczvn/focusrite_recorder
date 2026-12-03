package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.UsbInputDevice
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureStatus
import com.androidrecorder.capture.service.StopCause

/** A plain-language line for the recorder screen. */
data class RecorderMessage(val text: String, val isError: Boolean)

/** Everything the recorder screen draws except the meters, which update ten times a second on their own. */
data class RecorderUiState(
    val permissions: PermissionState = PermissionState(),
    val serviceBound: Boolean = false,
    val input: UsbInputDevice? = null,
    val settings: RecorderSettings = RecorderSettings(),
    val status: CaptureStatus = CaptureStatus(),
    val framesWritten: Long = 0,
    val droppedBlocks: Long = 0,
) {
    val isRecording: Boolean get() = status.phase == CapturePhase.STARTING || status.phase == CapturePhase.RECORDING

    val canRecord: Boolean get() = permissions.recordAudio && serviceBound && input != null && !status.isActive

    val canChangeSettings: Boolean get() = !status.isActive

    val elapsedMs: Long get() = framesWritten * 1000 / RecorderSettings.SAMPLE_RATE

    /** Ordered by importance: what stopped or endangers the recording first, then what to do next. */
    val messages: List<RecorderMessage>
        get() = buildList {
            stopMessage()?.let(::add)
            status.warning?.let { add(RecorderMessage(it, isError = false)) }
            if (droppedBlocks > 0) {
                add(RecorderMessage("$droppedBlocks audio blocks were lost because storage was too slow.", isError = true))
            }
            if (input == null && !status.isActive) add(RecorderMessage("Connect the USB audio interface to record.", isError = false))
            if (!permissions.notifications && permissions.recordAudio) {
                add(RecorderMessage("Notifications are off: there is no Stop button outside the app.", isError = false))
            }
        }

    /** Finished, complete, and nothing went wrong: the outcome is reported by a toast, not a banner. */
    val isCleanFinish: Boolean get() = status.phase == CapturePhase.FINISHED && status.fileIsFinal && stopReason() == null

    private fun stopReason(): String? {
        val routedAway = status.routedToRequested == false && status.routedDevice != null
        return when {
            routedAway -> "the audio moved away from the USB interface (to ${status.routedDevice}); audio from that input was not recorded"
            status.stopCause == StopCause.DEVICE_DETACHED -> "the USB interface was disconnected"
            status.error != null -> status.error
            else -> null
        }
    }

    private fun stopMessage(): RecorderMessage? {
        val reason = stopReason()
        return when {
            status.phase == CapturePhase.FAILED -> RecorderMessage("Could not record: ${status.error ?: "unknown error"}", isError = true)
            isCleanFinish -> null
            status.phase == CapturePhase.FINISHED -> finishedMessage(reason)
            reason != null && status.isActive -> RecorderMessage("Stopping: $reason", isError = true)
            else -> null
        }
    }

    private fun finishedMessage(reason: String?): RecorderMessage {
        val files = status.filePaths.size
        val saved = if (status.fileIsFinal) {
            "Saved $files ${if (files == 1) "file" else "files"} in Recordings/UsbCapture."
        } else {
            "The recording may be incomplete: ${status.stopped?.writerFailure ?: "the stop was not confirmed"}."
        }
        return if (reason == null) {
            RecorderMessage(saved, isError = !status.fileIsFinal)
        } else {
            RecorderMessage("Recording stopped: $reason. $saved", isError = true)
        }
    }
}
