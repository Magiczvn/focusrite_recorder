package com.androidrecorder.capture.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.audio.OutputMode
import java.util.Locale

class RecorderActions(
    val onGrantPermissions: () -> Unit,
    val onRecord: () -> Unit,
    val onStop: () -> Unit,
    val onClearClip: (Int) -> Unit,
    val onSelectOutput: (OutputMode) -> Unit,
    val onSelectPartMinutes: (Int?) -> Unit,
)

private val CHANNEL_LABELS = listOf("Input 1 · Mic", "Input 2 · Inst")

@Composable
fun RecorderScreen(state: RecorderUiState, meters: MeterState, actions: RecorderActions, modifier: Modifier = Modifier) {
    val stopping = state.status.isActive && !state.isRecording
    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        InputHeader(state)
        PermissionSection(state.permissions, actions.onGrantPermissions)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatElapsed(state.elapsedMs), style = MaterialTheme.typography.displayLarge)
            Text(FORMAT_LINE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Panel {
            meters.channels.forEachIndexed { i, meter ->
                LevelMeterBar(CHANNEL_LABELS.getOrElse(i) { "Input ${i + 1}" }, meter, onClearClip = { actions.onClearClip(i) })
            }
            MeterScale()
            Text(
                "Aim for peaks in the tinted band (−12 to −6 dB). Tap a meter to reset its clip lamp.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            RecordButton(
                recording = state.isRecording,
                stopping = stopping,
                enabled = state.isRecording || state.canRecord,
                onClick = if (state.isRecording) actions.onStop else actions.onRecord,
            )
        }
        state.messages.forEach { Banner(it.text, it.isError) }
        SettingsPanel(state, actions)
    }
}

@Composable
private fun InputHeader(state: RecorderUiState) {
    val connected = state.input != null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Usb, contentDescription = null, tint = if (connected) StudioColors.Signal else MaterialTheme.colorScheme.outline)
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPanel(state: RecorderUiState, actions: RecorderActions) {
    Panel {
        SectionTitle("Files")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            OUTPUT_CHOICES.forEachIndexed { i, (mode, label) ->
                SegmentedButton(
                    selected = state.settings.output == mode,
                    onClick = { actions.onSelectOutput(mode) },
                    shape = SegmentedButtonDefaults.itemShape(i, OUTPUT_CHOICES.size),
                    enabled = state.canChangeSettings,
                    colors = segmentColors(),
                    icon = {},
                    label = { Text(label, maxLines = 1) },
                )
            }
        }
        Caption(OUTPUT_DETAILS.getValue(state.settings.output))
        SectionTitle("New file every")
        val parts = listOf<Int?>(null) + RecorderSettings.PART_CHOICES
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            parts.forEachIndexed { i, minutes ->
                SegmentedButton(
                    selected = state.settings.partMinutes == minutes,
                    onClick = { actions.onSelectPartMinutes(minutes) },
                    shape = SegmentedButtonDefaults.itemShape(i, parts.size),
                    enabled = state.canChangeSettings,
                    colors = segmentColors(),
                    icon = {},
                    label = { Text(minutes?.let(::formatPartLength) ?: "Off", maxLines = 1) },
                )
            }
        }
        Caption(state.settings.partMinutes?.let { "A new set of files starts every $it minutes." } ?: "One set of files per take.")
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun segmentColors() = MaterialTheme.colorScheme.let {
    SegmentedButtonDefaults.colors(
        activeContainerColor = it.primaryContainer,
        activeContentColor = it.onPrimaryContainer,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = it.onSurfaceVariant,
        activeBorderColor = it.outline,
        inactiveBorderColor = it.outline,
    )
}

private fun formatPartLength(minutes: Int): String = if (minutes % 60 == 0) "${minutes / 60} h" else "$minutes min"

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private const val FORMAT_LINE = "48 kHz  ·  16-bit WAV  ·  Unprocessed"

private val OUTPUT_CHOICES = listOf(OutputMode.STEREO to "Stereo", OutputMode.SPLIT to "Mic + Inst", OutputMode.BOTH to "Both")

private val OUTPUT_DETAILS = mapOf(
    OutputMode.STEREO to "One stereo WAV: input 1 left, input 2 right.",
    OutputMode.SPLIT to "One mono WAV per input.",
    OutputMode.BOTH to "A stereo WAV plus one mono WAV per input.",
)

internal fun formatElapsed(ms: Long): String {
    val totalSeconds = ms / 1000
    return String.format(Locale.US, "%d:%02d:%02d", totalSeconds / 3600, totalSeconds / 60 % 60, totalSeconds % 60)
}
