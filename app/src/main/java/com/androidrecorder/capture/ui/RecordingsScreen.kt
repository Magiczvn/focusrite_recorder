package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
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
import androidx.compose.ui.text.font.FontFamily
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
        modifier = modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Recordings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp)) }
        state.message?.let { message ->
            item { Banner(message.text, message.isError) { TextButton(onClick = actions.onDismissMessage) { Text("OK") } } }
        }
        if (!state.loading && state.sessions.isEmpty()) item { Text("No recordings yet.") }
        items(state.sessions, key = { it.title }) { session ->
            SessionCard(session, state, actions, onRename = { renaming = session })
        }
        item { Text("Deleted recordings go to the system trash for 30 days.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 16.dp)) }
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
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(session.title, style = MaterialTheme.typography.titleMedium)
            val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(session.dateAddedSec * 1000))
            Text(
                listOfNotNull(date, formatElapsed(session.durationMs), formatSize(session.sizeBytes), session.formatLabel).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
            )
            when {
                recording -> Text("Recording…", color = MaterialTheme.colorScheme.primary)
                session.isIncomplete -> Text("Incomplete: the header does not match the data (the app may have been stopped). It still plays.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            session.tracks.forEach { (track, parts) ->
                parts.forEach { file -> FileRow(file, track, parts.size > 1, state.playback, enabled = !recording, actions) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onRename, enabled = !recording) { Text("Rename") }
                TextButton(onClick = { actions.onShare(session) }, enabled = !recording) { Text("Share") }
                TextButton(onClick = { actions.onTrash(session) }, enabled = !recording) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun FileRow(file: RecordingFile, track: String?, numbered: Boolean, playback: PlaybackState, enabled: Boolean, actions: RecordingsActions) {
    val loaded = playback.fileId == file.id
    val label = listOfNotNull(TRACK_LABELS[track], file.name.part?.takeIf { numbered }?.let { "part $it" }).joinToString(", ")
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { actions.onTogglePlay(file) }, enabled = enabled) { Text(if (loaded && playback.playing) "Pause" else "Play") }
        Text(label, modifier = Modifier.weight(1f))
        Text(formatElapsed(file.info?.durationMs ?: 0), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
    if (loaded && playback.durationMs > 0) {
        Slider(
            value = playback.positionMs.toFloat(),
            onValueChange = { actions.onSeek(it.toLong()) },
            valueRange = 0f..playback.durationMs.toFloat(),
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
        )
        Text("${formatElapsed(playback.positionMs)} / ${formatElapsed(playback.durationMs)}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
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
