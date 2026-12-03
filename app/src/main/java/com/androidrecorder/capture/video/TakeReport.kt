package com.androidrecorder.capture.video

import androidx.camera.video.VideoRecordEvent.Finalize
import com.androidrecorder.capture.storage.TakeFolder
import com.androidrecorder.capture.storage.VideoStore

/** CameraX finalize errors after which the MP4 is still complete and playable. */
internal val FINALIZE_KEEPS_FILE = setOf(
    Finalize.ERROR_NONE,
    Finalize.ERROR_SOURCE_INACTIVE,
    Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
    Finalize.ERROR_DURATION_LIMIT_REACHED,
    Finalize.ERROR_INSUFFICIENT_STORAGE,
)

internal fun describeFinalizeError(error: Int): String = when (error) {
    Finalize.ERROR_INSUFFICIENT_STORAGE -> "the phone ran out of storage"
    Finalize.ERROR_SOURCE_INACTIVE -> "the camera closed"
    Finalize.ERROR_FILE_SIZE_LIMIT_REACHED -> "the video reached its size limit"
    Finalize.ERROR_ENCODING_FAILED -> "the video encoder failed"
    Finalize.ERROR_NO_VALID_DATA -> "no video was recorded"
    else -> "the camera recording failed (error $error)"
}

/** The toast after a video take: what stopped it, then what was saved and where. */
internal fun takeReport(take: VideoTake, result: TakeFinisher.Result?): Pair<String, Boolean> {
    val wav = if (take.audioSaved == true) "WAV in ${TakeFolder.VIDEO.relativeDir}" else null
    val video = when (result) {
        is TakeFinisher.Result.WithSound -> "video with sound in ${VideoStore.RELATIVE_DIR}"
        is TakeFinisher.Result.VideoOnly -> "video without sound (${result.reason}) in ${VideoStore.RELATIVE_DIR}"
        is TakeFinisher.Result.Failed -> null
        null -> null
    }
    val saved = listOfNotNull(video, wav).joinToString(", ")
    val lost = (result as? TakeFinisher.Result.Failed)?.let { "The video could not be saved (${it.reason}). " } ?: ""
    return when {
        take.isClean && result is TakeFinisher.Result.WithSound -> "Saved ${take.name}: $saved." to false
        saved.isEmpty() -> "Video take failed: ${take.problem ?: "nothing was saved"}. $lost".trim() to true
        else -> "${take.problem?.let { "Video take stopped: $it. " } ?: ""}${lost}Saved $saved." to true
    }
}
