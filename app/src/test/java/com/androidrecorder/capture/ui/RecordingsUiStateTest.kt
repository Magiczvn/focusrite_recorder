package com.androidrecorder.capture.ui

import com.androidrecorder.capture.playback.PlaybackState
import com.androidrecorder.capture.storage.RecordingFile
import com.androidrecorder.capture.storage.RecordingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingsUiStateTest {
    private var nextId = 1L
    private fun session(title: String, vararg names: String) =
        RecordingSession(title, names.map { RecordingFile(nextId++, it, 1_000, 100, null) })

    private val stereo = session("guitar", "guitar.wav")
    private val split = session("live", "live-part01-inst.wav", "live-part01-mic.wav", "live-part02-inst.wav", "live-part02-mic.wav")
    private val recordingPart2 = setOf("Recordings/UsbCapture/live-part02-inst.wav", "Recordings/UsbCapture/live-part02-mic.wav")
    private val state = RecordingsUiState(sessions = listOf(stereo, split), loading = false)

    @Test
    fun anyGrowingFileMarksTheWholeTakeAsRecorded() {
        val recording = state.copy(recordingPaths = recordingPart2)
        assertTrue(recording.isBeingRecorded(split))
        assertFalse(recording.isBeingRecorded(stereo))
        assertFalse(state.isBeingRecorded(split))
    }

    @Test
    fun aFileNameThatOnlyEndsTheSameDoesNotMatch() {
        val recording = state.copy(recordingPaths = setOf("Recordings/UsbCapture/my guitar.wav"))
        assertFalse(recording.isBeingRecorded(stereo))
    }

    @Test
    fun selectAllAndBulkDeleteSkipTheTakeBeingRecorded() {
        val recording = state.copy(recordingPaths = recordingPart2, selected = setOf("guitar", "live"))
        assertEquals(setOf("guitar"), recording.selectableTitles())
        assertEquals(listOf(stereo), recording.pickedForTrash())
        assertEquals(setOf("guitar", "live"), state.selectableTitles())
    }

    @Test
    fun selectionModeFollowsTheSelection() {
        assertFalse(state.selecting)
        assertTrue(state.copy(selected = setOf("guitar")).selecting)
    }

    @Test
    fun pruneDropsTakesThatLeftTheList() {
        assertEquals(setOf("guitar"), RecordingsUiState.prune(setOf("guitar", "gone"), listOf(stereo, split)))
        assertEquals(emptySet<String>(), RecordingsUiState.prune(setOf("gone"), emptyList()))
    }

    @Test
    fun onlyTheCardWithTheLoadedFileSeesPlayback() {
        val playing = state.copy(playback = PlaybackState(fileId = split.files[2].id, playing = true, positionMs = 1_500, durationMs = 9_000))
        assertSame(playing.playback, playing.playbackFor(split))
        assertEquals(PlaybackState(), playing.playbackFor(stereo))
    }
}
