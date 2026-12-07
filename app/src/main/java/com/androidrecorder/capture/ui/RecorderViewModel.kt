package com.androidrecorder.capture.ui

import android.annotation.SuppressLint
import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.service.CaptureConnection
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureState
import com.androidrecorder.capture.service.CaptureStatus
import com.androidrecorder.capture.service.StopCause
import com.androidrecorder.capture.storage.AudioTakeShaper
import com.androidrecorder.capture.storage.RecordingName
import com.androidrecorder.capture.storage.RecordingRepository
import com.androidrecorder.capture.storage.TakeFolder
import com.androidrecorder.capture.storage.TakeName
import com.androidrecorder.capture.storage.TakeWavRewriter
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One-tap recording with the saved [RecorderSettings] from the first attached USB input. Main thread only. */
class RecorderViewModel(application: Application) : AndroidViewModel(application) {
    private val connection = CaptureConnection(application)
    private val settingsStore = RecorderSettingsStore(application)
    private val settings = MutableStateFlow(settingsStore.load())
    private val permissions = MutableStateFlow(PermissionState())
    private val meterState = MutableStateFlow(MeterState())
    private val repository = RecordingRepository(application.contentResolver)
    private val naming = MutableStateFlow<String?>(null)
    private val shaper = AudioTakeShaper(TakeWavRewriter(application.contentResolver))
    /** The last take's mono and normalise step; a rename waits for it, since it replaces the take's files. */
    private var shapeStep: Job? = null
    /** Set when the user taps Stop here, so only takes stopped from this screen ask for a name. */
    private var nameOnFinish = false

    /** The metering screens (Record, Video) on screen with the app started; idle metering runs only then. */
    private val visibleScreens = MutableStateFlow(emptySet<String>())
    private val leaving = mutableMapOf<String, Job>()
    private val liveMeter = LiveMeter(application, viewModelScope) { metrics ->
        meterState.update { it.update(metrics, SystemClock.elapsedRealtime()) }
    }

    val meters: StateFlow<MeterState> = meterState.asStateFlow()
    val notices = Notices()

    /** The take waiting for a name after Stop, or null when no name dialog is open. */
    val pendingName: StateFlow<String?> = naming.asStateFlow()

    val uiState: StateFlow<RecorderUiState> = combine(
        combine(permissions, settings, ::Pair),
        connection.service.map { it != null },
        connection.devices,
        CaptureState.status,
        CaptureState.metrics,
    ) { (granted, chosen), bound, inputs, status, metrics ->
        RecorderUiState(
            permissions = granted,
            serviceBound = bound,
            input = inputs.firstOrNull(),
            settings = chosen,
            status = status,
            // Whole seconds: the screen recomposes once a second, not on every 100 ms metrics tick.
            // Back to zero once the take has ended: the last take's length is in its name toast and the Library.
            elapsedSeconds = if (status.isActive) metrics.framesWritten / RecorderSettings.SAMPLE_RATE else 0,
            droppedBlocks = metrics.droppedBlocks,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecorderUiState())

    init {
        viewModelScope.launch {
            CaptureState.metrics.collect { metrics ->
                if (CaptureState.status.value.phase == CapturePhase.RECORDING) {
                    meterState.update { it.update(metrics, SystemClock.elapsedRealtime()) }
                }
            }
        }
        viewModelScope.launch {
            var wasActive = CaptureState.status.value.isActive
            CaptureState.status.collect { status ->
                if (!status.isActive) meterState.update { it.idle() }
                if (wasActive && !status.isActive) onTakeEnded(status)
                wasActive = status.isActive
            }
        }
        viewModelScope.launch {
            combine(visibleScreens, uiState) { screens, state ->
                state.input?.id?.takeIf { screens.isNotEmpty() && state.permissions.recordAudio && state.serviceBound && !state.status.isActive }
            }.collect(::meterIdle)
        }
    }

    /** Shows the input's levels while nothing records (null: stop), so the gain can be set before a take. */
    @SuppressLint("MissingPermission") // only called with an id when RECORD_AUDIO is granted (see the flow above)
    private fun meterIdle(deviceId: Int?) {
        if (deviceId != null && !liveMeter.isWatching(deviceId)) meterState.update { it.idle() }
        liveMeter.watch(deviceId)
    }

    /**
     * [screen] is a key per metering screen. A screen counts as gone only after [SCREEN_GONE_GRACE_MS], so a
     * switch between the Record and Video tabs keeps the input open instead of closing and reopening it.
     */
    fun setScreenVisible(screen: String, visible: Boolean) {
        leaving.remove(screen)?.cancel()
        if (visible) {
            visibleScreens.update { it + screen }
        } else {
            leaving[screen] = viewModelScope.launch {
                delay(SCREEN_GONE_GRACE_MS)
                visibleScreens.update { it - screen }
                leaving.remove(screen)
            }
        }
    }

    /** Closes the idle meter's input before another take opens it (a Video take starts its capture itself). */
    fun releaseInput() {
        liveMeter.stop()
        meterState.value = MeterState()
    }

    override fun onCleared() {
        liveMeter.stop()
        connection.close()
    }

    fun setPermissions(state: PermissionState) {
        permissions.value = state
    }

    fun record() {
        val state = uiState.value
        val input = state.input ?: return
        if (!state.canRecord) return
        // One record at a time: the take opens the same input the idle meter holds.
        releaseInput()
        val config = state.settings.toCaptureConfig()
        CaptureLog.line("recorder_start", "deviceId" to input.id, "output" to config.output, "partMinutes" to config.partMinutes)
        connection.service.value?.startCapture(input.id, config)
    }

    fun stop() {
        // Only a stop this tap actually requested asks for a name; a take that already ended does not.
        if (connection.service.value?.stopCapture(StopCause.USER) == true) nameOnFinish = true
    }

    /** Renames the take that just stopped; a blank or unchanged name keeps the default. */
    fun nameTake(newName: String) {
        val current = naming.value ?: return
        naming.value = null
        val title = RecordingRepository.sanitizeTitle(newName)
        if (title.isEmpty() || title == current) return notices.show("Saved as $current.")
        viewModelScope.launch {
            try {
                shapeStep?.join()
                withContext(Dispatchers.IO) {
                    val session = repository.load().firstOrNull { it.title == current } ?: throw IOException("the recording was not found")
                    repository.rename(session, title)
                }
                notices.show("Saved as $title.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notices.show("Could not rename (${e.message}). Saved as $current.", isError = true)
            }
        }
    }

    fun keepTakeName() {
        val current = naming.value ?: return
        naming.value = null
        notices.show("Saved as $current.")
    }

    /** Only a complete take is offered for naming; problems stay on screen as banners (see [RecorderUiState.messages]). */
    private fun onTakeEnded(status: CaptureStatus) {
        val stoppedHere = nameOnFinish
        nameOnFinish = false
        // The Video tab reports its own takes.
        if (status.take?.folder == TakeFolder.VIDEO) return
        // Split and Both takes already have one file per input; only a stereo-only take is made mono.
        val tracks = status.filePaths.map { RecordingName.parse(it.substringAfterLast('/')).track }
        val normalize = settings.value.normalize
        val take = status.take
        if (status.fileIsFinal && take != null && tracks.isNotEmpty()) {
            shapeStep = viewModelScope.launch { shapeTake(take, tracks, normalize) }
        }
        when (val outcome = TakeEnd.of(status, stoppedHere)) {
            is TakeEnd.AskName -> naming.value = outcome.title
            is TakeEnd.Saved -> notices.show("Saved ${outcome.files} ${if (outcome.files == 1) "file" else "files"} in Recordings/UsbCapture.")
            TakeEnd.ShowBanners -> Unit
        }
    }

    /** Mono when one input of a stereo-only take was empty, and peak normalisation when it is on (see [AudioTakeShaper]). */
    private suspend fun shapeTake(take: TakeName, tracks: List<String?>, normalize: Boolean) {
        val outcome = try {
            withContext(Dispatchers.IO) { shaper.shape(take, tracks, normalize) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CaptureLog.line("take_shape_failed", "take" to take.session, "cause" to e.javaClass.simpleName, "detail" to e.message)
            AudioTakeShaper.Outcome(null, emptyList(), failed = true)
        }
        takeShapeNotice(outcome)?.let { (text, isError) -> notices.show(text, isError = isError) }
    }

    fun clearClip(channel: Int) = meterState.update { it.clearClip(channel) }

    fun selectInput(input: InputChoice) = changeSettings { it.copy(input = input) }

    fun selectOutput(output: OutputMode) = changeSettings { it.copy(output = output) }

    fun selectNormalize(normalize: Boolean) = changeSettings { it.copy(normalize = normalize) }

    fun selectPartMinutes(minutes: Int?) = changeSettings { it.copy(partMinutes = minutes) }

    private fun changeSettings(change: (RecorderSettings) -> RecorderSettings) {
        if (!uiState.value.canChangeSettings) return
        settings.update(change)
        settingsStore.save(settings.value)
    }
}

/** Long enough to cover a tab switch (the old screen leaves before the new one reports in), short enough to release the mic promptly. */
private const val SCREEN_GONE_GRACE_MS = 500L
