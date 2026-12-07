package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.playback.PlaybackOutput

@Composable
fun PlaybackOutputSelector(selected: PlaybackOutput, onSelect: (PlaybackOutput) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutputButtons(selected, onSelect)
        if (selected == PlaybackOutput.BLUETOOTH) {
            Text(
                "Plays on the connected Bluetooth headphones or speaker; on the phone speaker when none is connected.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected == PlaybackOutput.INTERFACE) {
            Text(
                "On this phone, playing through the interface can disconnect it or stall the next recording. Replug it if that happens.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutputButtons(selected: PlaybackOutput, onSelect: (PlaybackOutput) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        PlaybackOutput.entries.forEachIndexed { i, output ->
            SegmentedButton(
                selected = output == selected,
                onClick = { onSelect(output) },
                shape = SegmentedButtonDefaults.itemShape(i, PlaybackOutput.entries.size),
                colors = studioSegmentColors(),
                icon = {},
                label = { Text(output.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}
