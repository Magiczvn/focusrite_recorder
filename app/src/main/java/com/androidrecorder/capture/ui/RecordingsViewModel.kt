package com.androidrecorder.capture.ui

import android.app.Application
import android.app.PendingIntent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.androidrecorder.capture.playback.PlaybackController
import com.androidrecorder.capture.playback.PlaybackOutput
import com.androidrecorder.capture.service.CaptureState
import com.androidrecorder.capture.storage.RecordingFile
import com.androidrecorder.capture.storage.RecordingRepository
import com.androidrecorder.capture.storage.RecordingSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The recordings list: loads on IO, reloads on MediaStore changes, owns playback. Main thread only. */
class RecordingsViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val repository = RecordingRepository(application.contentResolver)
    private val playback = PlaybackController(application, viewModelScope)
    private val sessions = MutableStateFlow<List<RecordingSession>?>(null)
    private val playbackOutput = MutableStateFlow(PlaybackOutput.load(application).also { playback.output = it })
    private val selected = MutableStateFlow<Set<String>>(emptySet())
    private val listFailed = MutableStateFlow(false)
    private var reloadJob: Job? = null
    private val watch = repository.observe { reload(RELOAD_DEBOUNCE_MS) }

    val notices = Notices()

    val uiState: StateFlow<RecordingsUiState> = combine(
        combine(sessions, listFailed, ::Pair), CaptureState.status, playback.state, playbackOutput, selected,
    ) { (list, failed), status, play, output, picked ->
        RecordingsUiState(
            sessions = list.orEmpty(),
            loading = list == null && !failed,
            listFailed = list == null && failed,
            recordingPaths = if (status.isActive) status.filePaths.toSet() else emptySet(),
            playback = play,
            playbackOutput = output,
            selected = picked,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecordingsUiState())

    init {
        reload()
        viewModelScope.launch {
            // Playback stops when a capture starts: the recording must not pick up the playback.
            var wasActive = CaptureState.status.value.isActive
            CaptureState.status.collect { status ->
                if (status.isActive && !wasActive) playback.stop()
                if (!status.isActive && wasActive) reload()
                wasActive = status.isActive
            }
        }
        viewModelScope.launch {
            playback.state.map { it.error }.distinctUntilChanged().filterNotNull().collect { show(it, isError = true) }
        }
    }

    override fun onCleared() {
        watch.close()
        playback.release()
    }

    /** MediaStore sends bursts of changes while files are written, so observer reloads wait [delayMs] for quiet. */
    fun reload(delayMs: Long = 0) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(delayMs)
            // A newer reload cancels this one; that cancellation is not a listing failure.
            try {
                val loaded = withContext(Dispatchers.IO) { repository.load() }
                sessions.value = loaded
                listFailed.value = false
                selected.update { RecordingsUiState.prune(it, loaded) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                listFailed.value = true
                show("Could not list recordings: ${e.message}", isError = true)
            }
        }
    }

    fun togglePlay(file: RecordingFile) {
        if (CaptureState.status.value.isActive) return show("Playback is off while recording.")
        playback.toggle(file.id, repository.uriOf(file))
    }

    fun seekTo(positionMs: Long) = playback.seekTo(positionMs)

    fun stopPlayback() = playback.stop()

    fun selectPlaybackOutput(output: PlaybackOutput) {
        playbackOutput.value = output
        playback.output = output
        PlaybackOutput.save(getApplication(), output)
    }

    fun rename(session: RecordingSession, newTitle: String) {
        if (uiState.value.isBeingRecorded(session)) return show("Stop the recording before renaming it.")
        playback.stop()
        viewModelScope.launch {
            try {
                val renamed = withContext(Dispatchers.IO) { repository.rename(session, newTitle) }
                show(if (renamed == 0) "The name did not change." else "Renamed $renamed ${if (renamed == 1) "file" else "files"}.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show("Rename failed: ${e.message}", isError = true)
            }
            reload()
        }
    }

    /** Null while the session is being recorded; otherwise a system trash request for the activity to launch. */
    fun trashRequest(session: RecordingSession): PendingIntent? {
        if (uiState.value.isBeingRecorded(session)) {
            show("Stop the recording before deleting it.")
            return null
        }
        return trash(listOf(session))
    }

    /** One trash request for every selected session; null when nothing is selected. */
    fun trashSelectedRequest(): PendingIntent? {
        val picked = uiState.value.pickedForTrash()
        return if (picked.isEmpty()) null else trash(picked)
    }

    fun onTrashResult(confirmed: Boolean) {
        // Kept in saved state: the system dialog can outlive this process.
        val count = saved.remove<Int>(KEY_PENDING_TRASH) ?: 0
        if (confirmed) {
            show(if (count == 0) "Moved to the trash." else "Moved $count ${if (count == 1) "recording" else "recordings"} to the trash.")
            selected.value = emptySet()
        } else {
            show("Nothing was deleted.")
        }
        reload()
    }

    /** Starts selection mode on the first pick; the session being recorded cannot be picked. */
    fun toggleSelection(session: RecordingSession) {
        if (uiState.value.isBeingRecorded(session)) return show("Stop the recording before selecting it.")
        selected.update { if (session.title in it) it - session.title else it + session.title }
    }

    fun selectAll() {
        selected.value = uiState.value.selectableTitles()
    }

    fun clearSelection() {
        selected.value = emptySet()
    }

    private fun trash(picked: List<RecordingSession>): PendingIntent {
        playback.stop()
        saved[KEY_PENDING_TRASH] = picked.size
        return repository.trashRequest(picked)
    }

    fun shareUris(session: RecordingSession): List<Uri> = session.files.map(repository::uriOf)

    private fun show(text: String, isError: Boolean = false) = notices.show(text, isError)

    private companion object {
        const val RELOAD_DEBOUNCE_MS = 500L
        const val KEY_PENDING_TRASH = "pending_trash"
    }
}
