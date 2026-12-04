package com.androidrecorder.capture.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.androidrecorder.capture.video.CameraStatus
import com.androidrecorder.capture.video.Lens
import com.androidrecorder.capture.video.VideoTake

data class CameraPermission(val granted: Boolean = false, val blocked: Boolean = false)

/**
 * The Video tab, kept apart from the Record tab: a full-screen preview with camera-app controls on
 * top of it. The camera is open only while this tab is shown, the camera permission is granted and the
 * activity is started; closing the tab or leaving the app ends a take. The Record tab's level rings sit
 * around the shutter, 20% smaller, and meter the input before a take as well.
 */
@Composable
fun VideoScreen(
    video: VideoViewModel,
    recorder: RecorderUiState,
    meters: MeterState,
    actions: RecorderActions,
    camera: CameraPermission,
    onGrantCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val take by video.take.collectAsState()
    val cameraStatus by video.camera.state.collectAsState()
    val addingSound by video.addingSound.collectAsState()
    val lens by video.lens.collectAsState()
    val countdown by video.countdown.collectAsState()
    val countdownOn by video.countdownEnabled.collectAsState()
    val since by video.recordingSince.collectAsState()
    val elapsedMs = rememberElapsedSince(since)
    KeepOrientationWhile(take.isActive)
    MeterWhileVisible("video", actions.onScreenVisible)
    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (!camera.granted) {
            CameraPermissionPrompt(camera, onGrantCamera, Modifier.align(Alignment.Center))
            return@Box
        }
        CameraPreview(video, lens)
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter), horizontalArrangement = Arrangement.SpaceBetween) {
                UsbPill(recorder.input?.name)
                TimerPill(elapsedMs, recording = take.phase == VideoTake.Phase.RECORDING)
            }
            countdown?.let { CountdownNumber(it, Modifier.align(Alignment.Center)) }
            Column(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                statusLine(take, cameraStatus, addingSound, recorder)?.let { (text, isError) -> StatusPill(text, isError) }
                Box(Modifier.fillMaxWidth()) {
                    if (!take.isActive) {
                        CountdownToggle(countdownOn, enabled = addingSound == null, onClick = video::toggleCountdown, modifier = Modifier.align(Alignment.CenterStart))
                    }
                    GainHaloMeters(
                        haloInputs(recorder, meters),
                        onClearClip = actions.onClearClip,
                        modifier = Modifier.align(Alignment.Center),
                        scale = RECORD_HALO_SCALE * VIDEO_SCALE,
                        backdrop = Scrim,
                    ) {
                        RecordButton(
                            recording = take.isActive,
                            stopping = take.phase == VideoTake.Phase.STOPPING,
                            enabled = take.isActive || video.canRecord(recorder),
                            onClick = if (take.isActive) video::stop else ({ startTake(video, recorder, actions) }),
                            scale = VIDEO_SCALE,
                        )
                    }
                    val other = if (lens == Lens.BACK) Lens.FRONT else Lens.BACK
                    if (!take.isActive && video.camera.hasLens(other)) {
                        RoundIconButton(
                            AppIcons.FlipCamera,
                            label = "Use ${other.label} camera",
                            enabled = cameraStatus !is CameraStatus.Opening,
                            onClick = { video.selectLens(other) },
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }
            }
        }
    }
}

/** The Video tab's rings and button: 20% smaller than the Record tab's. */
private const val VIDEO_SCALE = 0.8f

/** The take opens the input itself, so the idle meter lets go of it first; a refused start leaves the meter running. */
private fun startTake(video: VideoViewModel, recorder: RecorderUiState, actions: RecorderActions) {
    if (!video.canRecord(recorder)) return
    actions.onReleaseInput()
    video.record(recorder)
}

/** One line over the picture, most important first; null when there is nothing to say. */
private fun statusLine(take: VideoTake, camera: CameraStatus, addingSound: Float?, recorder: RecorderUiState): Pair<String, Boolean>? = when {
    camera is CameraStatus.Failed -> "Camera: ${camera.message}." to true
    addingSound != null -> "Adding the sound… ${(addingSound * 100).toInt()}%" to false
    take.phase == VideoTake.Phase.STARTING -> "Starting…" to false
    take.phase == VideoTake.Phase.COUNTDOWN -> "Tap stop to cancel" to false
    take.phase == VideoTake.Phase.STOPPING -> "Saving…" to false
    take.isActive -> null
    recorder.input == null -> "Connect the USB interface to film with its sound." to true
    !recorder.permissions.recordAudio -> "Microphone permission is needed: grant it on the Record tab." to true
    take.phase == VideoTake.Phase.ENDED && take.problem != null -> "Last take stopped: ${take.problem}" to true
    else -> null
}

@Composable
private fun CameraPreview(video: VideoViewModel, lens: Lens) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    // COMPATIBLE = TextureView: a SurfaceView sits under the window, so the black background would hide it.
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    DisposableEffect(owner, lens) {
        video.camera.bind(owner, previewView.surfaceProvider, lens)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) video.leave("the app left the screen")
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            video.leave("the Video tab was closed")
            video.camera.unbind()
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

/** A rotation recreates the activity and would close the camera, so it is held while a take runs. */
@Composable
private fun KeepOrientationWhile(active: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    LaunchedEffect(active) {
        activity.requestedOrientation = if (active) ActivityInfo.SCREEN_ORIENTATION_LOCKED else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}

@Composable
private fun CameraPermissionPrompt(camera: CameraPermission, onGrant: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (camera.blocked) "Camera access was denied permanently. Allow it in the app settings to film." else "Camera access is needed to film.",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = onGrant) { Text(if (camera.blocked) "Open settings" else "Allow camera") }
    }
}
