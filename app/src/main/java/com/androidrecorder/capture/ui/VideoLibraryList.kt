package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.playback.PlaybackState
import com.androidrecorder.capture.storage.VideoTakeItem

enum class LibrarySection(val label: String) { AUDIO("Audio"), VIDEO("Video"), TRASH("Trash") }

/** "Library" with the Audio | Video switch; video takes are kept apart from audio recordings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryTitleBar(section: LibrarySection, onSelect: (LibrarySection) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) {
        Text("Library", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        SingleChoiceSegmentedButtonRow(Modifier.width(240.dp)) {
            LibrarySection.entries.forEachIndexed { i, entry ->
                SegmentedButton(
                    selected = entry == section,
                    onClick = { onSelect(entry) },
                    shape = SegmentedButtonDefaults.itemShape(i, LibrarySection.entries.size),
                    colors = studioSegmentColors(),
                    icon = {},
                    label = { Text(entry.label, maxLines = 1) },
                )
            }
        }
    }
}

/** The Video section: one card per video take, newest first. [items] null while the first load runs. */
@Composable
internal fun VideoTakeList(items: List<VideoTakeItem>?, playback: PlaybackState, recording: Boolean, canDelete: Boolean, actions: VideoLibraryActions) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (!items.isNullOrEmpty()) {
                Text(
                    "${items.size} ${if (items.size == 1) "video take" else "video takes"}  ·  ${formatSize(items.sumOf { it.sizeBytes })}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (items != null && items.isEmpty()) {
            item { Text("No video takes yet. Takes you film on the Video tab appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(items.orEmpty(), key = { it.title }) { take ->
            VideoTakeCard(take, playback, recording, canDelete, actions)
        }
        item {
            Column(Modifier.padding(vertical = 16.dp)) {
                Text(
                    "Tap a picture to watch the video. The WAV is the take's sound before compression, for editing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}
