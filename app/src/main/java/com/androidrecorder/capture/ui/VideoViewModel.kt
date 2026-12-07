package com.androidrecorder.capture.ui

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
import com.androidrecorder.capture.storage.TakeFolder
import com.androidrecorder.capture.storage.TakeName
import com.androidrecorder.capture.storage.VideoStore
import com.androidrecorder.capture.video.CameraController
import com.androidrecorder.capture.video.CameraStatus
import com.androidrecorder.capture.video.Lens
import com.androidrecorder.capture.video.TakeFinisher
import com.androidrecorder.capture.video.VideoFileEvent
import com.androidrecorder.capture.video.VideoFileRecording
import com.androidrecorder.capture.video.VideoTake
import com.androidrecorder.capture.video.VideoTake.Effect
import com.androidrecorder.capture.video.VideoTake.Event
import com.androidrecorder.capture.video.takeReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs video takes: the USB capture from [CaptureState] plus the app's own video encoder, paired by
 * [VideoTake], with the optional 3-2-1 countdown between them. Owns the camera so the lens and a running
 * take survive recomposition. Main thread only.
 */
class VideoViewModel(application: Application) : AndroidViewModel(application) {
    private val connection = CaptureConnection(application)
    private val settingsStore = RecorderSettingsStore(application)
    private val takeState = MutableStateFlow(VideoTake())
    private val lensState = MutableStateFlow(Lens.BACK)
    private var takeName: TakeName? = null
    private var recording: VideoFileRecording? = null
    /** When the take's first video frame was captured (BOOTTIME), for lining up the sound. */
    private var frame0Ns: Long? = null
    /** The input the take keeps (USB channel, 0-based), read from the settings when its sound starts; null: both. */
    private var takeChannel: Int? = null
    /** Whether the take is peak-normalised when it is finished, read with [takeChannel]. */
    private var takeNormalize = false
    private val finisher = TakeFinisher(application)
    private val adding = MutableStateFlow<Float?>(null)
    private val since = MutableStateFlow<Long?>(null)
    private val countdownTimer = TakeCountdown(viewModelScope) { dispatch(Event.CountdownDone) }
    private val countdownSetting = CountdownSetting(application)

    val camera = CameraController(application)
    val take: StateFlow<VideoTake> = takeState.asStateFlow()
    val lens: StateFlow<Lens> = lensState.asStateFlow()
    val notices = Notices()

    /** Progress 0..1 while the sound is being added to the last take's MP4; null otherwise. */
    val addingSound: StateFlow<Float?> = adding.asStateFlow()

    /** The countdown number on screen; null when none runs. */
    val countdown: StateFlow<Int?> = countdownTimer.remaining
    val countdownEnabled: StateFlow<Boolean> = countdownSetting.enabled

    /** `SystemClock.elapsedRealtime()` when the video of the running take started; the timer counts from it. */
    val recordingSince: StateFlow<Long?> = since.asStateFlow()

    init {
        viewModelScope.launch { CaptureState.status.collect(::onAudioStatus) }
    }

    override fun onCleared() {
        leave("the app was closed")
        camera.unbind()
        connection.close()
    }

    /** [recorder] is the Record tab's state: the same input, permissions and idle check apply. */
    fun canRecord(recorder: RecorderUiState): Boolean =
        recorder.canRecord && camera.state.value is CameraStatus.Open && !takeState.value.isActive && adding.value == null

    fun record(recorder: RecorderUiState) {
        if (!canRecord(recorder)) return
        val name = TakeName.video()
        takeName = name
        frame0Ns = null
        CaptureLog.line("video_take_start", "take" to name.session, "lens" to lensState.value.label, "countdown" to countdownEnabled.value)
        dispatch(Event.Record(name.session, countdown = countdownEnabled.value))
    }

    fun stop() = dispatch(Event.Stop(reason = null))

    fun toggleCountdown() {
        if (!takeState.value.isActive) countdownSetting.toggle()
    }

    /** Ends a running take because the camera is going away (tab closed, app left). */
    fun leave(reason: String) {
        if (takeState.value.isActive) dispatch(Event.Stop(reason))
    }

    fun selectLens(lens: Lens) {
        if (!takeState.value.isActive) lensState.value = lens
    }

    private fun dispatch(event: Event) {
        val before = takeState.value
        val step = before.reduce(event)
        takeState.value = step.take
        if (before.phase != VideoTake.Phase.ENDED && step.take.phase == VideoTake.Phase.ENDED) onTakeEnded(step.take)
        // Effects may dispatch again (a start that fails at once); the state above is already current.
        step.effects.forEach(::run)
    }

    private fun run(effect: Effect) {
        val name = takeName ?: return
        when (effect) {
            Effect.START_AUDIO -> startAudio(name)
            Effect.START_COUNTDOWN -> countdownTimer.start()
            Effect.STOP_COUNTDOWN -> countdownTimer.cancel()
            Effect.START_VIDEO -> startVideo(name)
            Effect.STOP_VIDEO -> recording?.stop().also { recording = null }
            Effect.STOP_AUDIO -> connection.service.value?.stopCapture(StopCause.USER)
        }
    }

    private fun startAudio(name: TakeName) {
        val service = connection.service.value
        val input = connection.devices.value.firstOrNull()
        if (service == null || input == null) return dispatch(Event.AudioEnded(saved = false, problem = "the audio service or USB input is not ready"))
        // One stereo track, no timed parts: the MP4 gets that track; the Record tab's split settings do not apply.
        // The chosen input is picked from it when the take is finished, for the MP4 and the WAV alike.
        val settings = settingsStore.load()
        takeChannel = settings.input.channel
        takeNormalize = settings.normalize
        val config = settings.toCaptureConfig().copy(output = OutputMode.STEREO, partMinutes = null)
        service.startCapture(input.id, config, take = name)
        // startCapture is synchronous up to the engine start: a status that is not this take's means it never began.
        val status = CaptureState.status.value
        if (status.take != name) dispatch(Event.AudioEnded(saved = false, problem = status.error ?: "another capture is running"))
    }

    private fun startVideo(name: TakeName) {
        runCatching { camera.startRecording(VideoStore.cameraFile(getApplication(), name), ::onVideoEvent) }
            .onSuccess { recording = it }
            .onFailure {
                CaptureLog.line("video_start_failed", "cause" to it.javaClass.simpleName, "detail" to it.message)
                dispatch(Event.VideoEnded(saved = false, problem = "the camera could not start recording"))
            }
    }

    private fun onAudioStatus(status: CaptureStatus) {
        val take = status.take
        if (take == null || take != takeName || take.folder != TakeFolder.VIDEO) return
        when {
            // The clock arrives with the first audio block: the countdown and the video wait for real sound.
            status.phase == CapturePhase.RECORDING && status.routedToRequested == true && status.audioClock != null -> dispatch(Event.AudioRecording)
            // Stop from the notification or the Record tab is the user's stop too, not a failure.
            status.phase == CapturePhase.STOPPING && status.stopCause == StopCause.USER -> dispatch(Event.Stop(reason = null))
            !status.isActive -> dispatch(Event.AudioEnded(saved = status.fileIsFinal, problem = videoTakeAudioProblem(status)))
        }
    }

    private fun onVideoEvent(event: VideoFileEvent) {
        when (event) {
            is VideoFileEvent.Started -> {
                frame0Ns = event.frame0Ns
                since.value = SystemClock.elapsedRealtime()
                dispatch(Event.VideoStarted)
            }
            is VideoFileEvent.Finished -> {
                recording = null
                dispatch(Event.VideoEnded(event.saved, event.error))
            }
        }
    }

    private fun onTakeEnded(ended: VideoTake) {
        CaptureLog.line("video_take_ended", "take" to ended.name, "audioSaved" to ended.audioSaved, "videoSaved" to ended.videoSaved, "cancelled" to ended.cancelled, "problem" to ended.problem)
        since.value = null
        val name = takeName ?: return
        if (ended.cancelled) {
            viewModelScope.launch { finisher.discard(name) }
            return notices.show("Take cancelled.")
        }
        if (ended.videoSaved != true) {
            VideoStore.cameraFile(getApplication(), name).delete()
            return showReport(ended, null)
        }
        val lead = audioLeadFrames(CaptureState.status.value.takeIf { it.take == name }, frame0Ns)
        val channel = takeChannel
        val normalize = takeNormalize
        adding.value = 0f
        viewModelScope.launch {
            try {
                val result = finisher.finish(name, withSound = ended.audioSaved == true, audioLeadFrames = lead, channel = channel, normalize = normalize) { progress ->
                    // Called per video frame, thousands of times a second: publish whole percents only.
                    val percent = (progress * 100).toInt() / 100f
                    if (percent != adding.value) adding.value = percent
                }
                showReport(ended, result)
            } finally {
                adding.value = null
            }
        }
    }

    private fun showReport(ended: VideoTake, result: TakeFinisher.Result?) {
        val (text, isError) = takeReport(ended, result)
        notices.show(text, isError)
    }
}
