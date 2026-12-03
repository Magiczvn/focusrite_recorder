package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.storage.RecordingFile
import com.androidrecorder.capture.storage.RecordingSession
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class RecordingsActions(
    val onTogglePlay: (RecordingFile) -> Unit,
    val onSeek: (Long) -> Unit,
    val onRename: (RecordingSession, String) -> Unit,
    val onShare: (RecordingSession) -> Unit,
    val onTrash: (RecordingSession) -> Unit,
    val onDismissMessage: () -> Unit,
)

@Composable
fun RecordingsScreen(state: RecordingsUiState, actions: RecordingsActions, modifier: Modifier = Modifier) {
    var renaming by remember { mutableStateOf<RecordingSession?>(null) }
    LazyColumn(
        modifier = modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                Text("Library", style = MaterialTheme.typography.headlineSmall)
                if (state.sessions.isNotEmpty()) {
                    Text(
                        "${state.sessions.size} ${if (state.sessions.size == 1) "recording" else "recordings"}  ·  ${formatSize(state.sessions.sumOf { it.sizeBytes })}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        state.message?.let { message ->
            item { Banner(message.text, message.isError) { TextButton(onClick = actions.onDismissMessage) { Text("OK") } } }
        }
        if (!state.loading && state.sessions.isEmpty()) {
            item { Text("No recordings yet. Takes you record appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.sessions, key = { it.title }) { session ->
            SessionCard(session, state, actions, onRename = { renaming = session })
        }
        item {
            Text(
                "Deleted recordings go to the system trash for 30 days.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
    }
    renaming?.let { session ->
        RenameDialog(session.title, onDismiss = { renaming = null }) { title ->
            renaming = null
            actions.onRename(session, title)
        }
    }
}

@Composable
private fun SessionCard(session: RecordingSession, state: RecordingsUiState, actions: RecordingsActions, onRename: () -> Unit) {
    val recording = state.isBeingRecorded(session)
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(session.dateAddedSec * 1000))
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(session.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                listOfNotNull(formatElapsed(session.durationMs), formatSize(session.sizeBytes), session.formatLabel).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        session.tracks.forEach { (track, parts) ->
            parts.forEach { file -> FileRow(file, track, parts.size > 1, state.playback, enabled = !recording, actions) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                recording -> RecordingLamp(recording = true, ready = false)
                session.isIncomplete -> Text(
                    "Incomplete header · still plays",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.weight(1f))
            ActionIcon(AppIcons.Edit, "Rename", enabled = !recording, onClick = onRename)
            ActionIcon(AppIcons.Share, "Share", enabled = !recording) { actions.onShare(session) }
            ActionIcon(AppIcons.Delete, "Delete", enabled = !recording, tint = MaterialTheme.colorScheme.error) { actions.onTrash(session) }
        }
    }
}

@Composable
private fun ActionIcon(icon: ImageVector, label: String, enabled: Boolean, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = label, tint = if (enabled) tint else MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun FileRow(file: RecordingFile, track: String?, numbered: Boolean, playback: PlaybackState, enabled: Boolean, actions: RecordingsActions) {
    val loaded = playback.fileId == file.id
    val playing = loaded && playback.playing
    val label = listOfNotNull(TRACK_LABELS[track], file.name.part?.takeIf { numbered }?.let { "Part $it" }).joinToString("  ·  ")
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalIconButton(onClick = { actions.onTogglePlay(file) }, enabled = enabled, modifier = Modifier.size(40.dp)) {
                Icon(if (playing) AppIcons.Pause else AppIcons.Play, contentDescription = "${if (playing) "Pause" else "Play"} $label")
            }
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                if (loaded && playback.durationMs > 0) "${formatElapsed(playback.positionMs)} / ${formatElapsed(playback.durationMs)}" else formatElapsed(file.info?.durationMs ?: 0),
                style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                color = if (loaded) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (loaded && playback.durationMs > 0) {
            Slider(
                value = playback.positionMs.toFloat(),
                onValueChange = { actions.onSeek(it.toLong()) },
                valueRange = 0f..playback.durationMs.toFloat(),
                colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename recording") },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank() && text != current) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private val TRACK_LABELS = mapOf(null to "Stereo", "mic" to "Mic", "inst" to "Inst")

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%d KB", bytes / 1024)
}
