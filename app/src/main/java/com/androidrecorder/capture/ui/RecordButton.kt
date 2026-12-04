package com.androidrecorder.capture.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A transport-style button without a frame, on the Record tab (inside the level rings) and as the Video tab's
 * shutter: a molten dot that morphs into a stop square while recording. The state is read out through its
 * content description; the screens show "Stopping…" as text.
 */
@Composable
fun RecordButton(recording: Boolean, stopping: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, scale: Float = 1f) {
    val active = enabled && !stopping
    val discSize by animateDpAsState((if (recording) RECORD_STOP_SIZE else RECORD_DISC_SIZE) * scale, label = "size")
    val corner by animateDpAsState((if (recording) 12.dp else RECORD_DISC_SIZE / 2) * scale, label = "corner")
    val label = when {
        stopping -> "Stopping…"
        recording -> "Stop"
        else -> "Record"
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(RECORD_BUTTON_SIZE * scale)
            .clip(CircleShape)
            .clickable(enabled = active, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(
            Modifier
                .size(discSize)
                .alpha(if (active) 1f else 0.35f)
                .background(MoltenBrush, RoundedCornerShape(corner)),
        )
    }
}

/** The button's touch target. The level rings are laid out around [RECORD_DISC_SIZE]. */
internal val RECORD_BUTTON_SIZE = 96.dp

/** The record disc; the level rings are laid out around it. */
internal val RECORD_DISC_SIZE = 77.dp

/** The stop square the disc turns into while recording. */
private val RECORD_STOP_SIZE = 55.dp

/** Gold to lava, the same fill as the launcher icon's microphone; the level rings use it along their arc. */
internal val MoltenStops = listOf(StudioColors.Gold, StudioColors.Ember, StudioColors.Record)

internal val MoltenBrush = Brush.verticalGradient(MoltenStops)

/** "● REC" with a slow blink while recording, "READY"/"OFFLINE" otherwise. */
@Composable
fun RecordingLamp(recording: Boolean, ready: Boolean) {
    val blink by rememberInfiniteTransition(label = "rec").animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "blink",
    )
    val (text, color) = when {
        recording -> "REC" to StudioColors.Record
        ready -> "READY" to StudioColors.Signal
        else -> "OFFLINE" to MaterialTheme.colorScheme.outline
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).alpha(if (recording) blink else 1f).background(color, CircleShape))
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}
