package com.androidrecorder.capture.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.storage.RecordingFile
import com.androidrecorder.capture.storage.RecordingSession
import java.text.DateFormat
import java.util.Date

/**
 * One take in the Library. Takes only what it draws, so a playback tick recomposes the card that is
 * playing and not the whole list. In selection mode the card is a checkbox; otherwise a long-press
 * (or the "Select" accessibility action) starts selection and taps go to the buttons inside.
 */
@Composable
internal fun RecordingCard(
    session: RecordingSession,
    playback: PlaybackState,
    selecting: Boolean,
    picked: Boolean,
    recording: Boolean,
    actions: RecordingsActions,
    onRename: () -> Unit,
) {
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(session.dateAddedSec * 1000))
    val shape = MaterialTheme.shapes.large
    val haptics = LocalHapticFeedback.current
    val select = { actions.onToggleSelect(session) }
    val interaction = if (selecting) {
        Modifier.toggleable(value = picked, enabled = !recording, role = Role.Checkbox, onValueChange = { select() })
    } else {
        Modifier
            .pointerInput(session.title, recording) {
                detectTapGestures(onLongPress = {
                    if (!recording) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    select()
                })
            }
            .semantics { if (!recording) customActions = listOf(CustomAccessibilityAction("Select") { select(); true }) }
    }
    val card = Modifier
        .clip(shape)
        .then(interaction)
        .then(if (picked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
    Panel(card) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    session.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // Visual only: the whole card is the toggle, so the card's text is its label.
                if (selecting) Checkbox(checked = picked, onCheckedChange = null, enabled = !recording)
            }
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
            parts.forEach { file -> FileRow(file, track, parts.size > 1, playback, enabled = !recording && !selecting, actions) }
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
            if (selecting) return@Row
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
            FilledTonalIconButton(onClick = { actions.onTogglePlay(file) }, enabled = enabled, modifier = Modifier.size(48.dp)) {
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
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Position in $label" },
            )
        }
    }
}

private val TRACK_LABELS = mapOf(null to "Stereo", "mic" to "Mic", "inst" to "Inst")
