package com.androidrecorder.capture.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidrecorder.capture.playback.PlaybackState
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
internal fun ActionIcon(icon: ImageVector, label: String, enabled: Boolean, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = label, tint = if (enabled) tint else MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun FileRow(file: RecordingFile, track: String?, numbered: Boolean, playback: PlaybackState, enabled: Boolean, actions: RecordingsActions) {
    // A take's main file is stereo as recorded, but mono once an empty input was dropped.
    val trackLabel = if (track == null && file.info?.channels == 1) "Mono" else TRACK_LABELS[track]
    val label = listOfNotNull(trackLabel, file.name.part?.takeIf { numbered }?.let { "Part $it" }).joinToString("  ·  ")
    PlaybackRow(file.id, label, file.info?.durationMs ?: 0, playback, enabled, onToggle = { actions.onTogglePlay(file) }, onSeek = actions.onSeek)
}

private val TRACK_LABELS = mapOf(null to "Stereo", "mic" to "Mic", "inst" to "Inst")
