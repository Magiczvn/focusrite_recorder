package com.androidrecorder.capture.ui

import android.app.Application
import android.app.PendingIntent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RecordingsUiState(
    val sessions: List<RecordingSession> = emptyList(),
    val loading: Boolean = true,
    /** Paths (relative to shared storage) of the capture in progress; those files are still growing. */
    val recordingPaths: Set<String> = emptySet(),
    val playback: PlaybackState = PlaybackState(),
    val playbackOutput: PlaybackOutput = PlaybackOutput.SPEAKER,
) {
    fun isBeingRecorded(session: RecordingSession): Boolean =
        session.files.any { file -> recordingPaths.any { it.endsWith("/" + file.displayName) } }
}

/** The recordings list: loads on IO, reloads on MediaStore changes, owns playback. Main thread only. */
class RecordingsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = RecordingRepository(application.contentResolver)
    private val playback = PlaybackController(application, viewModelScope)
    private val sessions = MutableStateFlow<List<RecordingSession>?>(null)
    private val playbackOutput = MutableStateFlow(PlaybackOutput.load(application).also { playback.output = it })
    private var reloadJob: Job? = null
    private val watch = repository.observe { reload(RELOAD_DEBOUNCE_MS) }

    val notices = Notices()

    val uiState: StateFlow<RecordingsUiState> = combine(sessions, CaptureState.status, playback.state, playbackOutput) { list, status, play, output ->
        RecordingsUiState(
            sessions = list.orEmpty(),
            loading = list == null,
            recordingPaths = if (status.isActive) status.filePaths.toSet() else emptySet(),
            playback = play,
            playbackOutput = output,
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
                sessions.value = withContext(Dispatchers.IO) { repository.load() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show("Could not list recordings: ${e.message}", isError = true)
            }
        }
    }

    fun togglePlay(file: RecordingFile) {
        if (CaptureState.status.value.isActive) return show("Playback is off while recording.")
        playback.toggle(file.id, repository.uriOf(file))
    }

    fun seekTo(positionMs: Long) = playback.seekTo(positionMs)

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
                show("Renamed $renamed ${if (renamed == 1) "file" else "files"}.")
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
        playback.stop()
        return repository.trashRequest(session)
    }

    fun onTrashResult(confirmed: Boolean) {
        show(if (confirmed) "Moved to the trash." else "Nothing was deleted.")
        reload()
    }

    fun shareUris(session: RecordingSession): List<Uri> = session.files.map(repository::uriOf)

    private fun show(text: String, isError: Boolean = false) = notices.show(text, isError)

    private companion object {
        const val RELOAD_DEBOUNCE_MS = 500L
    }
}
