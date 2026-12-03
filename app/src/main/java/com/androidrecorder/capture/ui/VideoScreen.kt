package com.androidrecorder.capture.ui

import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.androidrecorder.capture.video.CameraController
import com.androidrecorder.capture.video.CameraStatus
import com.androidrecorder.capture.video.Lens

data class CameraPermission(val granted: Boolean = false, val blocked: Boolean = false)

/**
 * The Video tab, kept apart from the Record tab. The camera is open only while this tab is shown,
 * the camera permission is granted and the activity is started.
 */
@Composable
fun VideoScreen(
    recorder: RecorderUiState,
    meters: MeterState,
    camera: CameraPermission,
    onGrantCamera: () -> Unit,
    onClearClip: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        InputHeader(recorder)
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(MaterialTheme.shapes.medium).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (camera.granted) CameraPreview() else CameraPermissionPrompt(camera, onGrantCamera)
        }
        Panel {
            meters.channels.forEachIndexed { i, meter ->
                LevelMeterBar(CHANNEL_LABELS.getOrElse(i) { "Input ${i + 1}" }, meter, onClearClip = { onClearClip(i) })
            }
            MeterScale()
        }
    }
}

@Composable
private fun CameraPreview() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val controller = remember { CameraController(context.applicationContext) }
    // COMPATIBLE = TextureView: a SurfaceView sits under the window, so the Box background and clip would hide it.
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    var lens by rememberSaveable { mutableStateOf(Lens.BACK) }
    val status by controller.state.collectAsState()

    DisposableEffect(owner, lens) {
        controller.bind(owner, previewView.surfaceProvider, lens)
        onDispose { controller.unbind() }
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
            if (controller.hasLens(other)) {
                OutlinedButton(onClick = { lens = other }, enabled = status !is CameraStatus.Opening) {
                    Text("Use ${other.label} camera")
                }
            }
        }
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
