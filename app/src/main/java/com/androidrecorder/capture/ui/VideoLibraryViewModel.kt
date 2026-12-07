package com.androidrecorder.capture.ui

import android.app.Application
import android.app.PendingIntent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidrecorder.capture.playback.PlaybackController
import com.androidrecorder.capture.playback.PlaybackOutput
import com.androidrecorder.capture.playback.PlaybackState
import com.androidrecorder.capture.service.CaptureState
import com.androidrecorder.capture.storage.RecordingFile
import com.androidrecorder.capture.storage.VideoFile
import com.androidrecorder.capture.storage.VideoLibrary
import com.androidrecorder.capture.storage.VideoTakeItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Library's Video section: video takes and playback of their WAVs. Main thread only. */
class VideoLibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val library = VideoLibrary(application.contentResolver)
    private val playback = PlaybackController(application, viewModelScope)
    private val takes = MutableStateFlow<List<VideoTakeItem>?>(null)
    private var reloadJob: Job? = null
    private val watch = library.observe { reload(RELOAD_DEBOUNCE_MS) }

    /** Null until the first load finishes. */
    val items: StateFlow<List<VideoTakeItem>?> = takes.asStateFlow()
    val playbackState: StateFlow<PlaybackState> = playback.state
    val notices = Notices()

    init {
        reload()
        viewModelScope.launch {
            // As in the Audio section: nothing plays while a capture runs, and a finished take is listed.
            var wasActive = CaptureState.status.value.isActive
            CaptureState.status.collect { status ->
                if (status.isActive && !wasActive) playback.stop()
                if (!status.isActive && wasActive) reload()
                wasActive = status.isActive
            }
        }
        viewModelScope.launch {
            playback.state.map { it.error }.distinctUntilChanged().filterNotNull().collect { notices.show(it, isError = true) }
        }
    }

    override fun onCleared() {
        watch.close()
        playback.release()
    }

    fun reload(delayMs: Long = 0) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(delayMs)
            try {
                takes.value = withContext(Dispatchers.IO) { library.load() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (takes.value == null) takes.value = emptyList()
                notices.show("Could not list video takes: ${e.message}", isError = true)
            }
        }
    }

    fun togglePlay(file: RecordingFile) {
        if (CaptureState.status.value.isActive) return notices.show("Playback is off while recording.")
        // The speaker or interface choice is made in the Audio section and saved; read it each time.
        playback.output = PlaybackOutput.load(getApplication())
        playback.toggle(file.id, library.soundUri(file))
    }

    fun seekTo(positionMs: Long) = playback.seekTo(positionMs)

    fun stopPlayback() = playback.stop()

    /** Null when nothing may be deleted now; the system dialog that follows is the user's confirmation. */
    fun trashRequest(take: VideoTakeItem, addingSound: Boolean): PendingIntent? {
        if (CaptureState.status.value.isActive || addingSound) {
            notices.show("Wait until the take is saved before deleting it.")
            return null
        }
        // A trashed WAV must not keep playing.
        playback.stop()
        return library.trashRequest(take)
    }

    fun onTrashResult(confirmed: Boolean) {
        notices.show(if (confirmed) "Moved the video take to the trash." else "Nothing was deleted.")
        reload()
    }

    fun videoUri(file: VideoFile): Uri = library.videoUri(file)

    /** The video player takes over the sound: the WAV must not play on top of it. */
    fun uriToOpen(file: VideoFile): Uri {
        playback.stop()
        return library.videoUri(file)
    }

    private companion object {
        const val RELOAD_DEBOUNCE_MS = 500L
    }
}
