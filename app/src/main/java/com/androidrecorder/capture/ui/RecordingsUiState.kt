package com.androidrecorder.capture.ui

import com.androidrecorder.capture.playback.PlaybackOutput
import com.androidrecorder.capture.playback.PlaybackState
import com.androidrecorder.capture.storage.RecordingSession

data class RecordingsUiState(
    val sessions: List<RecordingSession> = emptyList(),
    val loading: Boolean = true,
    /** The last listing failed and nothing was listed before it; the Library offers a retry. */
    val listFailed: Boolean = false,
    /** Paths (relative to shared storage) of the capture in progress; those files are still growing. */
    val recordingPaths: Set<String> = emptySet(),
    val playback: PlaybackState = PlaybackState(),
    val playbackOutput: PlaybackOutput = PlaybackOutput.SPEAKER,
    /** Titles of the sessions picked for a bulk action; empty outside selection mode. */
    val selected: Set<String> = emptySet(),
) {
    val selecting: Boolean get() = selected.isNotEmpty()

    fun isBeingRecorded(session: RecordingSession): Boolean =
        session.files.any { file -> recordingPaths.any { it.endsWith("/" + file.displayName) } }

    /** Every title "All" may pick: the take being recorded is never selectable. */
    fun selectableTitles(): Set<String> = sessions.filterNot(::isBeingRecorded).mapTo(HashSet()) { it.title }

    /** The sessions a bulk delete acts on, re-checked against the capture in progress. */
    fun pickedForTrash(): List<RecordingSession> = sessions.filter { it.title in selected && !isBeingRecorded(it) }

    /**
     * Playback as one card sees it: the real state for the card whose file is loaded, an idle state for
     * every other card, so a position tick does not recompose the whole list.
     */
    fun playbackFor(session: RecordingSession): PlaybackState =
        if (session.files.any { it.id == playback.fileId }) playback else IDLE_PLAYBACK

    companion object {
        private val IDLE_PLAYBACK = PlaybackState()

        /** Keeps only the picks that are still listed (others were deleted or renamed elsewhere). */
        fun prune(selected: Set<String>, sessions: List<RecordingSession>): Set<String> {
            val titles = sessions.mapTo(HashSet()) { it.title }
            return selected.filterTo(HashSet()) { it in titles }
        }
    }
}
