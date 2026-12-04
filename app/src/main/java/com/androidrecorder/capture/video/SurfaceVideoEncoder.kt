package com.androidrecorder.capture.video

import android.annotation.SuppressLint
import android.util.Size
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.impl.ConstantObservable
import androidx.camera.core.impl.Observable
import androidx.camera.core.impl.Timebase
import androidx.camera.video.MediaSpec
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoOutput
import com.androidrecorder.capture.audio.CaptureLog
import java.io.File
import java.util.concurrent.Executor

/**
 * The app's own video output for CameraX `VideoCapture`, in place of CameraX's `Recorder`, so every
 * frame keeps its sensor time and a take can start on a keyframe at a chosen moment (phase 15).
 *
 * The only place that uses CameraX's restricted types (`ConstantObservable`, `Observable`, `Timebase`):
 * written against CameraX 1.3.4; check video takes on the device after any CameraX upgrade.
 * Main thread only, except the CameraX callbacks, which run on [mainExecutor].
 */
@SuppressLint("RestrictedApi")
class SurfaceVideoEncoder(private val mainExecutor: Executor) : VideoOutput {
    private var session: VideoEncoderSession? = null

    override fun getMediaSpec(): Observable<MediaSpec> = ConstantObservable.withValue(MEDIA_SPEC)

    override fun onSurfaceRequested(request: SurfaceRequest, timebase: Timebase) = open(request, timebase == Timebase.UPTIME)

    override fun onSurfaceRequested(request: SurfaceRequest) = open(request, uptimeBase = true)

    /** The `VideoCapture` use case feeding this output: 1920x1080 16:9 (closest lower size, else higher). */
    fun useCase(): VideoCapture<SurfaceVideoEncoder> = VideoCapture.Builder(this).setResolutionSelector(
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(VIDEO_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build(),
    ).build()

    /** Starts a recording into [file]; throws when the camera is not streaming or a recording runs. */
    fun startRecording(file: File, onEvent: (VideoFileEvent) -> Unit): VideoFileRecording =
        checkNotNull(session) { "the camera is not streaming" }.begin(file, onEvent)

    private fun open(request: SurfaceRequest, uptimeBase: Boolean) {
        val frameRate = request.expectedFrameRate.upper.takeIf { it > 0 } ?: DEFAULT_FRAME_RATE
        val opened = runCatching { VideoEncoderSession(request.resolution, frameRate, uptimeBase) }.getOrElse {
            CaptureLog.line("video_encoder_unavailable", "size" to request.resolution, "cause" to it.javaClass.simpleName, "detail" to it.message)
            request.willNotProvideSurface()
            return
        }
        CaptureLog.line("video_encoder_opened", "size" to request.resolution, "fps" to frameRate, "uptimeBase" to uptimeBase)
        // A previous session is closed by its own surface result below, once CameraX has let go of it.
        session = opened
        request.setTransformationInfoListener(mainExecutor) { opened.rotationDegrees = it.rotationDegrees }
        request.provideSurface(opened.surface, mainExecutor) {
            opened.close()
            if (session === opened) session = null
        }
    }

    private companion object {
        const val DEFAULT_FRAME_RATE = 30
        val VIDEO_SIZE = Size(1920, 1080)
        val MEDIA_SPEC: MediaSpec = MediaSpec.builder().configureVideo { it.setQualitySelector(QualitySelector.from(Quality.FHD)) }.build()
    }
}
