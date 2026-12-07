package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.playback.PlaybackState

/**
 * Play/pause, label and time for one WAV file; a seek bar while it is the loaded file. [fileId] is
 * matched against [playback] to tell whether this row is the one playing.
 */
@Composable
internal fun PlaybackRow(
    fileId: Long,
    label: String,
    fileDurationMs: Long,
    playback: PlaybackState,
    enabled: Boolean,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val loaded = playback.fileId == fileId
    val playing = loaded && playback.playing
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalIconButton(onClick = onToggle, enabled = enabled, modifier = Modifier.size(48.dp)) {
                Icon(if (playing) AppIcons.Pause else AppIcons.Play, contentDescription = "${if (playing) "Pause" else "Play"} $label")
            }
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                if (loaded && playback.durationMs > 0) "${formatElapsed(playback.positionMs)} / ${formatElapsed(playback.durationMs)}" else formatElapsed(fileDurationMs),
                style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                color = if (loaded) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (loaded && playback.durationMs > 0) {
            Slider(
                value = playback.positionMs.toFloat(),
                onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..playback.durationMs.toFloat(),
                colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Position in $label" },
            )
        }
    }
}
