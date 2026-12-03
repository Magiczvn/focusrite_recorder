package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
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

private val CHANNEL_LABELS = listOf("Mic (input 1)", "Inst (input 2)")

@Composable
fun RecorderScreen(state: RecorderUiState, meters: MeterState, actions: RecorderActions, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PermissionSection(state.permissions, actions.onGrantPermissions)
        Text(state.input?.let { "Input: ${it.name}" } ?: "No USB input", style = MaterialTheme.typography.titleMedium)
        Text(
            formatElapsed(state.elapsedMs),
            style = MaterialTheme.typography.displayMedium,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        RecordButton(state, actions)
        meters.channels.forEachIndexed { i, meter ->
            LevelMeterBar(CHANNEL_LABELS.getOrElse(i) { "Input ${i + 1}" }, meter, onClearClip = { actions.onClearClip(i) })
        }
        Text(
            "Aim for peaks in the shaded band (-12 to -6 dBFS). Tap a meter to reset its clip lamp.",
            style = MaterialTheme.typography.bodySmall,
        )
        state.messages.forEach { Banner(it.text, it.isError) }
        SettingsSection(state, actions)
    }
}

@Composable
private fun RecordButton(state: RecorderUiState, actions: RecorderActions) {
    val colors = MaterialTheme.colorScheme
    val stopping = state.status.isActive && !state.isRecording
    Button(
        onClick = if (state.isRecording) actions.onStop else actions.onRecord,
        enabled = state.isRecording || state.canRecord,
        colors = ButtonDefaults.buttonColors(containerColor = if (state.isRecording) colors.error else colors.primary),
        modifier = Modifier.fillMaxWidth().height(72.dp),
    ) {
        Text(
            when {
                stopping -> "Stopping…"
                state.isRecording -> "Stop"
                else -> "Record"
            },
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSection(state: RecorderUiState, actions: RecorderActions) {
    SectionTitle("Files")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OUTPUT_LABELS.forEach { (mode, label) ->
            FilterChip(
                selected = state.settings.output == mode,
                onClick = { actions.onSelectOutput(mode) },
                enabled = state.canChangeSettings,
                label = { Text(label) },
            )
        }
    }
    SectionTitle("New file every")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf<Int?>(null) + RecorderSettings.PART_CHOICES).forEach { minutes ->
            FilterChip(
                selected = state.settings.partMinutes == minutes,
                onClick = { actions.onSelectPartMinutes(minutes) },
                enabled = state.canChangeSettings,
                label = { Text(minutes?.let { "$it min" } ?: "Off") },
            )
        }
    }
    Text("48 kHz, 16-bit WAV, unprocessed input.", style = MaterialTheme.typography.bodySmall)
}

private val OUTPUT_LABELS = listOf(
    OutputMode.STEREO to "One stereo file",
    OutputMode.SPLIT to "Mic and Inst files",
    OutputMode.BOTH to "Both",
)

internal fun formatElapsed(ms: Long): String {
    val totalSeconds = ms / 1000
    return String.format(Locale.US, "%d:%02d:%02d", totalSeconds / 3600, totalSeconds / 60 % 60, totalSeconds % 60)
}
