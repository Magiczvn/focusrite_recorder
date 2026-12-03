package com.androidrecorder.capture.video

import android.content.Context
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.video.VideoCapture
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.storage.TakeName
import com.androidrecorder.capture.storage.VideoStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Lens(val selector: CameraSelector, val label: String) {
    BACK(CameraSelector.DEFAULT_BACK_CAMERA, "back"),
    FRONT(CameraSelector.DEFAULT_FRONT_CAMERA, "front"),
}

sealed interface CameraStatus {
    data object Off : CameraStatus
    data object Opening : CameraStatus
    data class Open(val lens: Lens) : CameraStatus
    data class Failed(val message: String) : CameraStatus
}

/**
 * Binds the preview and a video-only [VideoCapture] to a lifecycle. CameraX audio is never enabled:
 * the sound comes from the USB capture, and a camera that opened a mic would compete with it.
 * Binding [VideoCapture] already now proves the preview + 1080p video stream combination opens.
 * Main thread only.
 */
class CameraController(private val context: Context) {
    private val status = MutableStateFlow<CameraStatus>(CameraStatus.Off)
    val state: StateFlow<CameraStatus> = status.asStateFlow()

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var video: VideoCapture<Recorder>? = null
    private var stateObserver: Observer<CameraState>? = null
    /** Bumped on every bind and unbind, so a provider that arrives after [unbind] binds nothing. */
    private var generation = 0

    fun bind(owner: LifecycleOwner, surfaceProvider: Preview.SurfaceProvider, lens: Lens) {
        val requested = ++generation
        status.value = CameraStatus.Opening
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (requested != generation) return@addListener
            runCatching { future.get() }
                .onSuccess { bindNow(it, owner, surfaceProvider, lens) }
                .onFailure { fail("camera service unavailable", it) }
        }, ContextCompat.getMainExecutor(context))
    }

    fun unbind() {
        generation++
        detachObserver()
        provider?.unbindAll()
        camera = null
        video = null
        status.value = CameraStatus.Off
    }

    /**
     * Starts a video-only recording of [take] into [VideoStore]. Audio is never enabled. [onEvent]
     * runs on the main thread. Throws if the camera is not bound or the recorder refuses to start.
     */
    fun startRecording(take: TakeName, onEvent: (VideoRecordEvent) -> Unit): Recording {
        val capture = checkNotNull(video) { "the camera is not open" }
        return capture.output
            .prepareRecording(context, VideoStore.outputOptions(context.contentResolver, take))
            .start(ContextCompat.getMainExecutor(context)) { onEvent(it) }
    }

    fun hasLens(lens: Lens): Boolean = provider?.let { runCatching { it.hasCamera(lens.selector) }.getOrDefault(false) } ?: (lens == Lens.BACK)

    private fun bindNow(provider: ProcessCameraProvider, owner: LifecycleOwner, surfaceProvider: Preview.SurfaceProvider, lens: Lens) {
        this.provider = provider
        detachObserver()
        provider.unbindAll()
        // 16:9 like the video stream, so the preview frames what is recorded.
        val preview = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY).build())
            .build()
            .also { it.setSurfaceProvider(surfaceProvider) }
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD)))
            .build()
        val video = VideoCapture.withOutput(recorder)
        val bound = runCatching { provider.bindToLifecycle(owner, lens.selector, preview, video) }
            .getOrElse { return fail("the ${lens.label} camera could not be opened", it) }
        camera = bound
        this.video = video
        val observer = Observer<CameraState> { onCameraState(it, lens) }
        stateObserver = observer
        bound.cameraInfo.cameraState.observe(owner, observer)
        CaptureLog.line("camera_bound", "lens" to lens.label)
    }

    private fun onCameraState(state: CameraState, lens: Lens) {
        val error = state.error
        status.value = when {
            error != null -> CameraStatus.Failed(describe(error.code))
            state.type == CameraState.Type.OPEN -> CameraStatus.Open(lens)
            state.type == CameraState.Type.CLOSED -> CameraStatus.Off
            else -> CameraStatus.Opening
        }
        if (error != null) CaptureLog.line("camera_error", "lens" to lens.label, "code" to error.code, "type" to state.type)
    }

    private fun detachObserver() {
        val observer = stateObserver ?: return
        camera?.cameraInfo?.cameraState?.removeObserver(observer)
        stateObserver = null
    }

    private fun fail(message: String, cause: Throwable) {
        CaptureLog.line("camera_failed", "message" to message, "cause" to cause.javaClass.simpleName, "detail" to cause.message)
        status.value = CameraStatus.Failed(message)
    }

    private fun describe(code: Int): String = when (code) {
        CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> "another app is using the camera"
        CameraState.ERROR_CAMERA_DISABLED -> "the camera is disabled on this phone"
        CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Do Not Disturb is blocking the camera"
        CameraState.ERROR_STREAM_CONFIG -> "the camera refused the preview and video streams together"
        else -> "the camera stopped (error $code)"
    }
}
