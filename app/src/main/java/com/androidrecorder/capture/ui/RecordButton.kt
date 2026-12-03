package com.androidrecorder.capture.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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

/** A transport-style button: a red dot that morphs into a stop square while recording. */
@Composable
fun RecordButton(recording: Boolean, stopping: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val active = enabled && !stopping
    val ring = if (active) StudioColors.Steel else MaterialTheme.colorScheme.outlineVariant
    val innerSize by animateDpAsState(if (recording) 34.dp else 64.dp, label = "inner")
    val corner by animateDpAsState(if (recording) 8.dp else 32.dp, label = "corner")
    val label = when {
        stopping -> "Stopping…"
        recording -> "Stop"
        else -> "Record"
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .border(BorderStroke(4.dp, ring), CircleShape)
                .clickable(enabled = active, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
        ) {
            Box(
                Modifier
                    .size(innerSize)
                    .alpha(if (active) 1f else 0.35f)
                    .background(MoltenBrush, RoundedCornerShape(corner)),
            )
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Gold to lava, the same fill as the launcher icon's microphone. */
internal val MoltenBrush = Brush.verticalGradient(listOf(StudioColors.Gold, StudioColors.Ember, StudioColors.Record))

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
