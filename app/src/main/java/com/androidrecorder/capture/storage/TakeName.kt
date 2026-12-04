package com.androidrecorder.capture.storage

import java.time.LocalDateTime

/** Where a take's WAV files go. Video takes are kept apart: the Audio library lists [AUDIO] only. */
enum class TakeFolder(val relativeDir: String) {
    AUDIO(RecordingStore.RELATIVE_DIR),
    VIDEO("${RecordingStore.RELATIVE_DIR}/Video"),
}

/** A take's base name ([RecordingStore.sessionName] by default) and the folder its WAV files go to. */
data class TakeName(val session: String, val folder: TakeFolder) {
    companion object {
        fun audio(now: LocalDateTime = LocalDateTime.now()) = TakeName(RecordingStore.sessionName(now), TakeFolder.AUDIO)
        fun video(now: LocalDateTime = LocalDateTime.now()) = TakeName(RecordingStore.sessionName(now), TakeFolder.VIDEO)
    }
}
