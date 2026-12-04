package com.androidrecorder.capture.video

import com.androidrecorder.capture.storage.TakeFolder
import com.androidrecorder.capture.storage.VideoStore
import java.util.Locale

/** The toast after a video take: what stopped it, then what was saved and where. */
internal fun takeReport(take: VideoTake, result: TakeFinisher.Result?): Pair<String, Boolean> {
    val uncut = result is TakeFinisher.Result.WithSound && result.synced && !result.wavAligned
    val wav = if (take.audioSaved == true) "WAV${if (uncut) " (not cut to the video's start)" else ""} in ${TakeFolder.VIDEO.relativeDir}" else null
    val video = when (result) {
        is TakeFinisher.Result.WithSound -> {
            val notes = listOfNotNull(
                result.monoChannel?.let { "mono, Input ${it + 1} only" },
                result.gainDb?.let { String.format(Locale.US, "normalized +%.1f dB", it) },
                "not synced".takeIf { !result.synced },
            )
            "video with sound${if (notes.isEmpty()) "" else notes.joinToString(", ", " (", ")")} in ${VideoStore.RELATIVE_DIR}"
        }
        is TakeFinisher.Result.VideoOnly -> "video without sound (${result.reason}) in ${VideoStore.RELATIVE_DIR}"
        is TakeFinisher.Result.Failed -> null
        null -> null
    }
    val saved = listOfNotNull(video, wav).joinToString(", ")
    val lost = (result as? TakeFinisher.Result.Failed)?.let { "The video could not be saved (${it.reason}). " } ?: ""
    return when {
        take.isClean && result is TakeFinisher.Result.WithSound && result.synced && !uncut -> "Saved ${take.name}: $saved." to false
        saved.isEmpty() -> "Video take failed: ${take.problem ?: "nothing was saved"}. $lost".trim() to true
        else -> "${take.problem?.let { "Video take stopped: $it. " } ?: ""}${lost}Saved $saved." to true
    }
}
