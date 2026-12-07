package com.androidrecorder.capture.ui

import android.net.Uri
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.playback.PlaybackState
import com.androidrecorder.capture.storage.RecordingFile
import com.androidrecorder.capture.storage.VideoFile
import com.androidrecorder.capture.storage.VideoTakeItem
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class VideoLibraryActions(
    val videoUri: (VideoFile) -> Uri,
    val onOpenVideo: (VideoFile) -> Unit,
    val onTogglePlay: (RecordingFile) -> Unit,
    val onSeek: (Long) -> Unit,
    val onTrash: (VideoTakeItem) -> Unit,
)

/** One video take: a thumbnail that opens the MP4 in the system player, then its WAV with play and seek. */
@Composable
internal fun VideoTakeCard(take: VideoTakeItem, playback: PlaybackState, recording: Boolean, canDelete: Boolean, actions: VideoLibraryActions) {
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(take.dateAddedSec * 1000))
    Panel(Modifier.clip(MaterialTheme.shapes.large)) {
        take.video?.let { VideoThumbnail(it, actions) }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(take.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                listOfNotNull(take.video?.let { formatElapsed(it.durationMs) }, formatSize(take.sizeBytes)).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val sound = take.sound
        if (sound == null) {
            Text("No sound file for this take.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else {
            val parts = sound.files.sortedBy { it.name.part ?: 0 }
            parts.forEach { file ->
                val label = listOfNotNull("Sound (WAV)", file.name.part?.takeIf { parts.size > 1 }?.let { "Part $it" }).joinToString("  ·  ")
                PlaybackRow(file.id, label, file.info?.durationMs ?: 0, playback, enabled = !recording, onToggle = { actions.onTogglePlay(file) }, onSeek = actions.onSeek)
            }
        }
        if (take.video == null) {
            Text("The video file is missing (deleted, or its sound is still being added).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            ActionIcon(AppIcons.Delete, "Delete ${take.title}", enabled = canDelete, tint = MaterialTheme.colorScheme.error) { actions.onTrash(take) }
        }
    }
}

@Composable
private fun VideoThumbnail(video: VideoFile, actions: VideoLibraryActions) {
    val context = LocalContext.current
    val thumbnail by produceState<ImageBitmap?>(null, video.id) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(actions.videoUri(video), Size(THUMB_W, THUMB_H), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(Color.Black)
            .clickable(onClickLabel = "Play video", role = Role.Button) { actions.onOpenVideo(video) },
    ) {
        thumbnail?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(200.dp)) }
        Box(Modifier.size(56.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Play, contentDescription = "Play video ${video.title}", tint = Color.White, modifier = Modifier.size(32.dp))
        }
    }
}

private const val THUMB_W = 640
private const val THUMB_H = 360
