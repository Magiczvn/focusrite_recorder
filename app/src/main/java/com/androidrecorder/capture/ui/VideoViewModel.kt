package com.androidrecorder.capture.ui

import android.app.Application
import android.net.Uri
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureState
import com.androidrecorder.capture.service.CaptureStatus
import com.androidrecorder.capture.service.StopCause
import com.androidrecorder.capture.storage.TakeFolder
import com.androidrecorder.capture.storage.TakeName
import com.androidrecorder.capture.storage.VideoStore
import com.androidrecorder.capture.video.CameraController
import com.androidrecorder.capture.video.CameraStatus
import com.androidrecorder.capture.video.FINALIZE_KEEPS_FILE
import com.androidrecorder.capture.video.Lens
import com.androidrecorder.capture.video.TakeFinisher
import com.androidrecorder.capture.video.describeFinalizeError
import com.androidrecorder.capture.video.takeReport
import com.androidrecorder.capture.video.VideoTake
import com.androidrecorder.capture.video.VideoTake.Effect
import com.androidrecorder.capture.video.VideoTake.Event
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs video takes: the USB capture from [CaptureState] plus a video-only CameraX recording, paired
 * by [VideoTake]. Owns the camera so the lens and a running take survive recomposition. Main thread only.
 */
class VideoViewModel(application: Application) : AndroidViewModel(application) {
    private val connection = CaptureConnection(application)
    private val settingsStore = RecorderSettingsStore(application)
    private val takeState = MutableStateFlow(VideoTake())
    private val lensState = MutableStateFlow(Lens.BACK)
    private var takeName: TakeName? = null
    private var recording: Recording? = null
    private val finisher = TakeFinisher(application)
    private val adding = MutableStateFlow<Float?>(null)

    val camera = CameraController(application)
    val take: StateFlow<VideoTake> = takeState.asStateFlow()
    val lens: StateFlow<Lens> = lensState.asStateFlow()
    val notices = Notices()

    /** Progress 0..1 while the sound is being added to the last take's MP4; null otherwise. */
    val addingSound: StateFlow<Float?> = adding.asStateFlow()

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
        CaptureLog.line("video_take_start", "take" to name.session, "lens" to lensState.value.label)
        dispatch(Event.Record(name.session))
    }

    fun stop() = dispatch(Event.Stop(reason = null))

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
        val config = settingsStore.load().toCaptureConfig().copy(output = OutputMode.STEREO, partMinutes = null)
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
        if (status.take == null || status.take != takeName || status.take.folder != TakeFolder.VIDEO) return
        when {
            status.phase == CapturePhase.RECORDING && status.routedToRequested == true -> dispatch(Event.AudioRecording)
            // Stop from the notification or the Record tab is the user's stop too, not a failure.
            status.phase == CapturePhase.STOPPING && status.stopCause == StopCause.USER -> dispatch(Event.Stop(reason = null))
            !status.isActive -> dispatch(Event.AudioEnded(saved = status.fileIsFinal, problem = audioProblem(status)))
        }
    }

    private fun onVideoEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Start -> {
                CaptureLog.line("video_started", "take" to takeName?.session)
                dispatch(Event.VideoStarted)
            }
            is VideoRecordEvent.Finalize -> {
                recording = null
                val saved = event.outputResults.outputUri != Uri.EMPTY && event.error in FINALIZE_KEEPS_FILE
                CaptureLog.line("video_finalized", "take" to takeName?.session, "error" to event.error, "saved" to saved, "detail" to event.cause?.message)
                dispatch(Event.VideoEnded(saved, problem = if (event.error == VideoRecordEvent.Finalize.ERROR_NONE) null else describeFinalizeError(event.error)))
            }
        }
    }

    private fun onTakeEnded(ended: VideoTake) {
        CaptureLog.line("video_take_ended", "take" to ended.name, "audioSaved" to ended.audioSaved, "videoSaved" to ended.videoSaved, "problem" to ended.problem)
        val name = takeName ?: return
        if (ended.videoSaved != true) {
            VideoStore.cameraFile(getApplication(), name).delete()
            return showReport(ended, null)
        }
        adding.value = 0f
        viewModelScope.launch {
            try {
                val result = finisher.finish(name, withSound = ended.audioSaved == true, audioLeadUs = AUDIO_LEAD_US) { progress ->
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

    /** Only the reason: the Record tab's sentences name the audio folder and would contradict the toast. */
    private fun audioProblem(status: CaptureStatus): String? = when {
        status.phase == CapturePhase.FAILED -> "the audio could not start (${status.error ?: "unknown error"})"
        else -> RecorderUiState(status = status).stopReason()
            ?: "the sound file may be incomplete".takeIf { !status.fileIsFinal }
            ?: "Android silenced the input during the take".takeIf { status.silencedAtFrames != null }
    }

    private companion object {
        /** How long the sound starts before the first video frame. Measured and set in phase 15. */
        const val AUDIO_LEAD_US = 0L
    }
}
