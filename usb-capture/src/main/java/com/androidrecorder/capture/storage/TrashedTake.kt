package com.androidrecorder.capture.storage

/**
 * One file in the system trash. [displayName] is the name MediaStore keeps while trashed (`.trashed-<expiry>-<name>`);
 * [expiresSec] is when Android deletes it for good. [isMovie]: an MP4 in the video collection, else a WAV.
 * [videoTake]: the file belongs to a video take (its MP4, or a WAV from the Video folder).
 */
data class TrashedFile(
    val id: Long,
    val isMovie: Boolean,
    val displayName: String,
    val sizeBytes: Long,
    val expiresSec: Long,
    val videoTake: Boolean,
) {
    val originalName: String get() = originalName(displayName)

    /** The take this file belongs to, as the Library names it: part and track suffixes dropped. */
    val title: String get() = if (isMovie) originalName.substringBeforeLast('.') else RecordingName.parse(originalName).session

    companion object {
        private val TRASHED_PREFIX = Regex("""^\.trashed-\d+-""")

        /** The file's name before it was trashed. */
        fun originalName(displayName: String): String = displayName.replaceFirst(TRASHED_PREFIX, "")
    }
}

/** Every trashed file of one take, as the Library deleted it: an audio take, or a video take's MP4 and WAV. */
data class TrashedTake(val title: String, val videoTake: Boolean, val files: List<TrashedFile>) {
    val sizeBytes: Long get() = files.sumOf { it.sizeBytes }

    /** When the first of its files is deleted for good. */
    val expiresSec: Long get() = files.minOf { it.expiresSec }

    /** A stable key for lists: an audio and a video take may share a title. */
    val key: String get() = "${if (videoTake) "video" else "audio"}/$title"

    companion object {
        /** Groups [files] by take, the most recently deleted first (the latest expiry). */
        fun group(files: List<TrashedFile>): List<TrashedTake> =
            files.groupBy { it.videoTake to it.title }
                .map { (key, grouped) -> TrashedTake(key.second, key.first, grouped.sortedBy { it.originalName }) }
                .sortedByDescending { take -> take.files.maxOf { it.expiresSec } }
    }
}
