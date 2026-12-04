package com.androidrecorder.capture.ui

import com.androidrecorder.capture.service.CaptureStatus
import com.androidrecorder.capture.storage.RecordingName

/** What the Record tab does when a take ends. */
sealed interface TakeEnd {
    /** A clean take stopped from the Record tab: offer to name it, prefilled with [title]. */
    data class AskName(val title: String) : TakeEnd

    /** A clean take stopped elsewhere (notification, time limit): a toast is enough. */
    data class Saved(val files: Int) : TakeEnd

    /** Something went wrong: the banners in [RecorderUiState.messages] say what, nothing else is shown. */
    data object ShowBanners : TakeEnd

    companion object {
        fun of(status: CaptureStatus, stoppedHere: Boolean): TakeEnd {
            if (!status.fileIsFinal || !RecorderUiState(status = status).isCleanFinish) return ShowBanners
            val title = status.filePaths.firstOrNull()?.substringAfterLast('/')?.let { RecordingName.parse(it).session }
            return if (stoppedHere && title != null) AskName(title) else Saved(status.filePaths.size)
        }
    }
}
