package com.androidrecorder.capture.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.audio.OutputMode

/** The recorder's saved settings; they apply to the next take, and are locked while one is running. */
@Composable
fun SettingsScreen(state: RecorderUiState, actions: RecorderActions, onClose: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onClose)
    val settings = state.settings
    val enabled = state.canChangeSettings
    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(AppIcons.ArrowBack, contentDescription = "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }
        if (!enabled) Banner("Settings are locked while a take is recording.", isError = false)
        Panel {
            SectionTitle("Record from")
            Choices(INPUT_CHOICES, settings.input, enabled, actions.onSelectInput)
            Caption(INPUT_DETAILS.getValue(settings.input))
            if (settings.input == InputChoice.BOTH) {
                SectionTitle("Files")
                Choices(OUTPUT_CHOICES, settings.output, enabled, actions.onSelectOutput)
                Caption(OUTPUT_DETAILS.getValue(settings.output))
            }
        }
        Panel {
            SectionTitle("Loudness")
            Choices(LOUDNESS_CHOICES, settings.normalize, enabled, actions.onSelectNormalize)
            Caption(
                if (settings.normalize) {
                    "After each take the loudest peak is raised to −1 dB (at most +30 dB), audio and video. " +
                        "It raises the noise too: turn up the gain on the Scarlett first."
                } else {
                    "Files keep the level the Scarlett sent."
                },
            )
        }
        Panel {
            SectionTitle("New file every")
            Choices(PART_CHOICES, settings.partMinutes, enabled, actions.onSelectPartMinutes)
            Caption(settings.partMinutes?.let { "A new set of files starts every $it minutes." } ?: "One set of files per take.")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choices(choices: List<Pair<T, String>>, selected: T, enabled: Boolean, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        choices.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                enabled = enabled,
                colors = studioSegmentColors(),
                icon = {},
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun formatPartLength(minutes: Int): String = if (minutes % 60 == 0) "${minutes / 60} h" else "$minutes min"

private val INPUT_CHOICES = listOf(InputChoice.INST to "Inst", InputChoice.MIC to "Mic", InputChoice.BOTH to "Both")

private val INPUT_DETAILS = mapOf(
    InputChoice.INST to "Input 1 (instrument/line jack) only, as one mono WAV.",
    InputChoice.MIC to "Input 2 (XLR mic) only, as one mono WAV.",
    InputChoice.BOTH to "Both inputs. A take where one input stays silent is saved as mono.",
)

private val LOUDNESS_CHOICES = listOf(false to "Raw", true to "Normalize")

private val OUTPUT_CHOICES = listOf(OutputMode.STEREO to "Stereo", OutputMode.SPLIT to "Inst + Mic", OutputMode.BOTH to "All three")

private val OUTPUT_DETAILS = mapOf(
    OutputMode.STEREO to "One stereo WAV: input 1 left, input 2 right.",
    OutputMode.SPLIT to "One mono WAV per input.",
    OutputMode.BOTH to "A stereo WAV plus one mono WAV per input.",
)

private val PART_CHOICES: List<Pair<Int?, String>> =
    listOf<Pair<Int?, String>>(null to "Off") + RecorderSettings.PART_CHOICES.map { it to formatPartLength(it) }
