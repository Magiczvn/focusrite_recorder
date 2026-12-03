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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * The Video tab, kept apart from the Record tab. The camera is open only while this tab is shown, the
 * camera permission is granted and the activity is started; closing the tab or leaving the app ends a take.
 */
@Composable
fun VideoScreen(
    video: VideoViewModel,
    recorder: RecorderUiState,
    meters: MeterState,
    camera: CameraPermission,
    onGrantCamera: () -> Unit,
    onClearClip: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val take by video.take.collectAsState()
    val cameraStatus by video.camera.state.collectAsState()
    val addingSound by video.addingSound.collectAsState()
    KeepOrientationWhile(take.isActive)
    Column(
        modifier = modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InputHeader(recorder)
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(MaterialTheme.shapes.medium).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (camera.granted) CameraPreview(video, take, cameraStatus) else CameraPermissionPrompt(camera, onGrantCamera)
        }
        Panel {
            meters.channels.forEachIndexed { i, meter ->
                LevelMeterBar(CHANNEL_LABELS.getOrElse(i) { "Input ${i + 1}" }, meter, onClearClip = { onClearClip(i) })
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(formatElapsed(if (take.isActive) recorder.elapsedMs else 0), style = MaterialTheme.typography.headlineMedium)
                Text(addingSound?.let { "Adding the sound… ${(it * 100).toInt()}%" } ?: takeLine(take), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RecordButton(
                recording = take.phase == VideoTake.Phase.RECORDING || take.phase == VideoTake.Phase.STARTING,
                stopping = take.phase == VideoTake.Phase.STOPPING,
                enabled = take.isActive || video.canRecord(recorder),
                onClick = if (take.isActive) video::stop else ({ video.record(recorder) }),
            )
        }
    }
}

private fun takeLine(take: VideoTake): String = when (take.phase) {
    VideoTake.Phase.IDLE -> "Video with the USB inputs as sound. Leaving this tab stops a take."
    VideoTake.Phase.STARTING -> "Starting the USB audio, then the camera…"
    VideoTake.Phase.RECORDING -> "Recording ${take.name}"
    VideoTake.Phase.STOPPING -> "Saving…"
    VideoTake.Phase.ENDED -> if (take.problem == null) "Last take: ${take.name}" else "Stopped: ${take.problem}"
}

@Composable
private fun CameraPreview(video: VideoViewModel, take: VideoTake, status: CameraStatus) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lens by video.lens.collectAsState()
    // COMPATIBLE = TextureView: a SurfaceView sits under the window, so the Box background and clip would hide it.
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

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.BottomCenter).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (status as? CameraStatus.Failed)?.let { Banner("Camera: ${it.message}.", isError = true) }
            val other = if (lens == Lens.BACK) Lens.FRONT else Lens.BACK
            if (!take.isActive && video.camera.hasLens(other)) {
                OutlinedButton(onClick = { video.selectLens(other) }, enabled = status !is CameraStatus.Opening) {
                    Text("Use ${other.label} camera")
                }
            }
        }
    }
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
private fun CameraPermissionPrompt(camera: CameraPermission, onGrant: () -> Unit) {
    Column(
        Modifier.padding(24.dp),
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
