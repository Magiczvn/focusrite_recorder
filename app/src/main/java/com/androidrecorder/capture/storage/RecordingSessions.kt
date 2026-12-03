package com.androidrecorder.capture.storage

import com.androidrecorder.capture.audio.WavInfo

/**
 * One file in Recordings/UsbCapture; [id] is its MediaStore id. [info] is null when the header could not be read.
 * [track] is null for the stereo file and "inst" or "mic" for split files.
 */
data class RecordingFile(
    val id: Long,
    val displayName: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val info: WavInfo?,
) {
    val name: RecordingName = RecordingName.parse(displayName)
}

/** `<session>[-partNN][-mic|-inst].wav`, the names [RecordingStore] creates. */
data class RecordingName(val session: String, val part: Int?, val track: String?) {
    fun withSession(newSession: String): String = RecordingStore.fileName(newSession, part, track)

    companion object {
        private val PATTERN = Regex("""^(.+?)(?:-part(\d{2,}))?(?:-(mic|inst))?\.wav$""", RegexOption.IGNORE_CASE)

        fun parse(displayName: String): RecordingName {
            val match = PATTERN.matchEntire(displayName) ?: return RecordingName(displayName.substringBeforeLast('.'), null, null)
            val (session, part, track) = match.destructured
            return RecordingName(session, part.toIntOrNull(), track.lowercase().ifEmpty { null })
        }

        /**
         * Why [title] (already sanitised) cannot name a take, or null. A take's files must parse back to
         * [title], so a name that itself ends like a part or track suffix would split or merge takes.
         */
        fun titleProblem(title: String): String? {
            if (title.isEmpty()) return "Enter a name."
            if (title.startsWith('.')) return "A name cannot start with a dot."
            val back = parse("$title.wav")
            if (back.session != title || back.part != null || back.track != null) {
                return "A name cannot end in -mic, -inst or -part with a number."
            }
            return null
        }
    }
}

/** Every file of one capture: the stereo and/or split tracks, each possibly in several parts. */
data class RecordingSession(val title: String, val files: List<RecordingFile>) {
    val dateAddedSec: Long get() = files.maxOf { it.dateAddedSec }
    val sizeBytes: Long get() = files.sumOf { it.sizeBytes }

    /** Tracks in display order (stereo, inst, mic), each with its parts in order. */
    val tracks: Map<String?, List<RecordingFile>>
        get() = files.groupBy { it.name.track }
            .toSortedMap(compareBy { TRACK_ORDER.indexOf(it) })
            .mapValues { (_, parts) -> parts.sortedBy { it.name.part ?: 0 } }

    /** The longest track: every track of a session holds the same frames unless a file failed. */
    val durationMs: Long get() = tracks.values.maxOfOrNull { parts -> parts.sumOf { it.info?.durationMs ?: 0 } } ?: 0

    val isIncomplete: Boolean get() = files.any { it.info?.isComplete != true }

    val formatLabel: String?
        get() = files.firstNotNullOfOrNull { it.info }?.let { info ->
            val khz = if (info.sampleRate % 1000 == 0) "${info.sampleRate / 1000}" else "${info.sampleRate / 1000.0}"
            "$khz kHz ${info.formatLabel}"
        }

    companion object {
        private val TRACK_ORDER = listOf(null, "inst", "mic")

        /** Groups files by session name, newest session first. */
        fun group(files: List<RecordingFile>): List<RecordingSession> =
            files.groupBy { it.name.session }
                .map { (title, members) -> RecordingSession(title, members) }
                .sortedByDescending { it.dateAddedSec }
    }
}
