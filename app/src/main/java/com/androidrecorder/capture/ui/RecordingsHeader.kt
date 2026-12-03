package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

/** "Library" title with the number of recordings and their total size. */
@Composable
internal fun LibraryHeader(state: RecordingsUiState) {
    Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
        Text("Library", style = MaterialTheme.typography.headlineSmall)
        if (state.sessions.isNotEmpty()) {
            Text(
                "${plural(state.sessions.size, "recording")}  ·  ${formatSize(state.sessions.sumOf { it.sizeBytes })}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Replaces the header while sessions are selected: close, count and size, select all, delete. */
@Composable
internal fun SelectionBar(state: RecordingsUiState, actions: RecordingsActions) {
    val picked = state.sessions.filter { it.title in state.selected }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        IconButton(onClick = actions.onClearSelection) { Icon(AppIcons.Close, contentDescription = "Cancel selection") }
        Column(Modifier.weight(1f)) {
            Text("${picked.size} selected", style = MaterialTheme.typography.titleMedium)
            Text(
                formatSize(picked.sumOf { it.sizeBytes }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = actions.onSelectAll) { Text("All") }
        IconButton(onClick = actions.onTrashSelected, enabled = picked.isNotEmpty()) {
            Icon(AppIcons.Delete, contentDescription = "Delete selected", tint = MaterialTheme.colorScheme.error)
        }
    }
}

private fun plural(count: Int, noun: String) = "$count ${if (count == 1) noun else noun + "s"}"

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%d KB", bytes / 1024)
}
