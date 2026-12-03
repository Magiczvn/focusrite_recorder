package com.androidrecorder.capture.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.storage.RecordingFile
import com.androidrecorder.capture.storage.RecordingSession

class RecordingsActions(
    val onTogglePlay: (RecordingFile) -> Unit,
    val onSeek: (Long) -> Unit,
    val onSelectPlaybackOutput: (PlaybackOutput) -> Unit,
    val onRename: (RecordingSession, String) -> Unit,
    val onShare: (RecordingSession) -> Unit,
    val onTrash: (RecordingSession) -> Unit,
    val onToggleSelect: (RecordingSession) -> Unit,
    val onSelectAll: () -> Unit,
    val onClearSelection: () -> Unit,
    val onTrashSelected: () -> Unit,
    val onRetryList: () -> Unit,
)

@Composable
fun RecordingsScreen(state: RecordingsUiState, actions: RecordingsActions, modifier: Modifier = Modifier) {
    // The title, not the session: it survives rotation, and a take that left the list closes the dialog.
    var renamingTitle by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = state.selecting, onBack = actions.onClearSelection)
    Column(modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
        // Outside the list so it stays visible however far the list is scrolled.
        if (state.selecting) SelectionBar(state, actions)
        SessionList(state, actions, onRename = { renamingTitle = it.title })
    }
    val renaming = renamingTitle?.let { title -> state.sessions.find { it.title == title } }
    if (renaming != null && !state.selecting) {
        NameDialog(
            title = "Rename recording",
            current = renaming.title,
            confirmLabel = "Rename",
            dismissLabel = "Cancel",
            requireChange = true,
            onDismiss = { renamingTitle = null },
        ) { title ->
            renamingTitle = null
            actions.onRename(renaming, title)
        }
    }
}

@Composable
private fun SessionList(state: RecordingsUiState, actions: RecordingsActions, onRename: (RecordingSession) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!state.selecting) item { LibraryHeader(state) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Play through")
                PlaybackOutputSelector(state.playbackOutput, actions.onSelectPlaybackOutput)
            }
        }
        when {
            state.listFailed -> item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Could not list recordings.", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = actions.onRetryList) { Text("Try again") }
                }
            }
            !state.loading && state.sessions.isEmpty() -> item {
                Text("No recordings yet. Takes you record appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(state.sessions, key = { it.title }) { session ->
            RecordingCard(
                session = session,
                playback = state.playbackFor(session),
                selecting = state.selecting,
                picked = session.title in state.selected,
                recording = state.isBeingRecorded(session),
                actions = actions,
                onRename = { onRename(session) },
            )
        }
        item {
            Text(
                "Long-press a recording to select several. Deleted recordings go to the system trash for 30 days.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
    }
}
