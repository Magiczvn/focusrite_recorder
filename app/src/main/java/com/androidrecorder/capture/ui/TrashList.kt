package com.androidrecorder.capture.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.storage.TrashedTake
import kotlin.math.ceil

class TrashActions(
    val onRestore: (TrashedTake) -> Unit,
    val onDelete: (TrashedTake) -> Unit,
    val onEmpty: () -> Unit,
)

/** The Library's Trash section. [items] null while the first load runs; [nowSec] drives the days left. */
@Composable
internal fun TrashList(items: List<TrashedTake>?, nowSec: Long, actions: TrashActions) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Deleted takes stay here for 30 days, then Android removes them. They are not in the Gallery or My Files recycle bins.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!items.isNullOrEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${items.size} ${if (items.size == 1) "take" else "takes"}  ·  ${formatSize(items.sumOf { it.sizeBytes })}",
                            style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = actions.onEmpty) { Text("Empty trash", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        if (items != null && items.isEmpty()) {
            item { Text("The trash is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(items.orEmpty(), key = { it.key }) { take -> TrashCard(take, nowSec, actions) }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TrashCard(take: TrashedTake, nowSec: Long, actions: TrashActions) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(take.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(
                    if (take.videoTake) "Video" else "Audio",
                    "${take.files.size} ${if (take.files.size == 1) "file" else "files"}",
                    formatSize(take.sizeBytes),
                    daysLeft(take.expiresSec, nowSec),
                ).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.padding(top = 4.dp)) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { actions.onDelete(take) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = { actions.onRestore(take) }) { Text("Restore") }
        }
    }
}

/** Whole days until Android deletes the take, rounded up so a take is never shown as 0 days while it is still there. */
internal fun daysLeft(expiresSec: Long, nowSec: Long): String {
    val days = ceil((expiresSec - nowSec).coerceAtLeast(0) / 86_400.0).toInt()
    return when (days) {
        0 -> "deleted today"
        1 -> "1 day left"
        else -> "$days days left"
    }
}
