package com.androidrecorder.capture.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.audio.SourceChoice
import java.util.Locale

class RecorderActions(
    val onGrantPermissions: () -> Unit,
    val onScreenVisible: (Boolean) -> Unit,
    val onRecord: () -> Unit,
    val onStop: () -> Unit,
    val onClearClip: (Int) -> Unit,
    val onSelectInput: (InputChoice) -> Unit,
    val onSelectOutput: (OutputMode) -> Unit,
    val onSelectPartMinutes: (Int?) -> Unit,
    val onSelectNormalize: (Boolean) -> Unit,
    val onNameTake: (String) -> Unit,
    val onKeepTakeName: () -> Unit,
)

private val CHANNEL_LABELS = listOf("Inst", "Mic")

@Composable
fun RecorderScreen(state: RecorderUiState, meters: MeterState, actions: RecorderActions, modifier: Modifier = Modifier) {
    MeterWhileVisible(actions.onScreenVisible)
    var showSettings by rememberSaveable { mutableStateOf(false) }
    if (showSettings) return SettingsScreen(state, actions, onClose = { showSettings = false }, modifier = modifier)
    val stopping = state.status.isActive && !state.isRecording
    Column(modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
        InputHeader(state, onOpenSettings = { showSettings = true })
        // The rest is centred in the space under the header and scrolls when it does not fit.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            ) {
                PermissionSection(state.permissions, actions.onGrantPermissions)
                TakeClock(state, stopping)
                Panel {
                    val shown = state.settings.input.channel?.let(::listOf) ?: meters.channels.indices.toList()
                    val inputs = shown.map { HaloInput(it, CHANNEL_LABELS.getOrElse(it) { "Input ${it + 1}" }, meters.channels[it]) }
                    GainHaloMeters(inputs, onClearClip = actions.onClearClip, modifier = Modifier.fillMaxWidth()) {
                        RecordButton(
                            recording = state.isRecording,
                            stopping = stopping,
                            enabled = state.isRecording || state.canRecord,
                            onClick = if (state.isRecording) actions.onStop else actions.onRecord,
                        )
                    }
                    inputs.forEach { GainHintLine(it) }
                    Text(
                        "Aim for peaks in the tinted band (−12 to −6 dB). Tap a ring to reset its clip.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.messages.forEach { Banner(it.text, it.isError) }
            }
        }
    }
}

/** Elapsed time and the file format; while a take is being finished, says so in place of the format. */
@Composable
private fun TakeClock(state: RecorderUiState, stopping: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(formatElapsed(state.elapsedMs), style = MaterialTheme.typography.displayLarge)
        if (stopping) {
            Text("Stopping… saving the take", style = MaterialTheme.typography.bodySmall, color = StudioColors.Ember)
        } else {
            Text(formatLine(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Shown above every tab: a take stopped from the Record tab is named even if the user moved on. */
@Composable
fun TakeNameDialog(pendingName: String?, actions: RecorderActions) {
    pendingName ?: return
    NameDialog(
        title = "Name this recording",
        current = pendingName,
        confirmLabel = "Save",
        dismissLabel = "Keep",
        requireChange = false,
        onDismiss = actions.onKeepTakeName,
        onConfirm = actions.onNameTake,
    )
}

@Composable
private fun InputHeader(state: RecorderUiState, onOpenSettings: () -> Unit) {
    val connected = state.input != null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Usb, contentDescription = null, tint = if (connected) StudioColors.Ember else MaterialTheme.colorScheme.outline)
        }
        Column(Modifier.weight(1f)) {
            Text(state.input?.name ?: "No USB interface", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (connected) "USB audio input" else "Connect the interface to record",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RecordingLamp(recording = state.isRecording, ready = state.canRecord)
        IconButton(onClick = onOpenSettings) { Icon(AppIcons.Settings, contentDescription = "Settings") }
    }
}

/**
 * The source the platform accepted for this take ("Raw input" for UNPROCESSED, which is also what is requested
 * before a take); the source detail is on the Diagnostics tab, and a fallback gets its own banner.
 */
private fun formatLine(state: RecorderUiState): String {
    val source = state.status.started?.sourceUsed
    val label = if (source == null || source == SourceChoice.UNPROCESSED) "Raw input" else sourceLabel(source)
    return "48 kHz  ·  16-bit WAV  ·  $label"
}

internal fun formatElapsed(ms: Long): String {
    val totalSeconds = ms / 1000
    return String.format(Locale.US, "%d:%02d:%02d", totalSeconds / 3600, totalSeconds / 60 % 60, totalSeconds % 60)
}

/** Reports the Record screen as visible while it is composed and the app is started (idle metering follows it). */
@Composable
private fun MeterWhileVisible(onVisible: (Boolean) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(onVisible)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> current(true)
                Lifecycle.Event.ON_STOP -> current(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            current(false)
        }
    }
}

@Composable
private fun GainHintLine(input: HaloInput) {
    val hint = gainHint(input.meter)
    Text(
        "${input.label} · ${formatDb(input.meter.holdDb)} · ${hint.text}",
        style = MaterialTheme.typography.bodyMedium,
        color = when (hint) {
            GainHint.GOOD -> StudioColors.Gold
            GainHint.HOT -> StudioColors.Ember
            GainHint.CLIPPED -> StudioColors.Clip
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}
