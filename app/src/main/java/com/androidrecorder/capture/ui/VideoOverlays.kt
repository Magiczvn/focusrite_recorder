package com.androidrecorder.capture.ui

import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Translucent dark backing so overlay text stays readable on any picture. */
private val Scrim = Color.Black.copy(alpha = 0.45f)

@Composable
internal fun OverlayPill(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Scrim).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/** The USB interface name with a green dot when it is ready, grey when it is missing. */
@Composable
internal fun UsbPill(name: String?, modifier: Modifier = Modifier) {
    OverlayPill(modifier.widthIn(max = 200.dp)) {
        Box(Modifier.size(8.dp).background(if (name != null) StudioColors.Signal else Color.Gray, CircleShape))
        Text(
            name ?: "No USB interface",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Elapsed time; a blinking red dot while recording, as camera apps show it. */
@Composable
internal fun TimerPill(elapsedMs: Long, recording: Boolean, modifier: Modifier = Modifier) {
    val blink by rememberInfiniteTransition(label = "rec").animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "blink",
    )
    OverlayPill(modifier) {
        if (recording) Box(Modifier.size(8.dp).alpha(blink).background(StudioColors.Record, CircleShape))
        Text(formatElapsed(elapsedMs), style = MaterialTheme.typography.titleSmall, color = Color.White)
    }
}

/** A short line over the picture (starting, adding sound, why the last take stopped). */
@Composable
internal fun StatusPill(text: String, isError: Boolean, modifier: Modifier = Modifier) {
    OverlayPill(modifier.widthIn(max = 320.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) StudioColors.Hot else Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Camera-app shutter in the Record button's style: steel ring, molten disc that shrinks to a rounded square while recording. */
@Composable
internal fun ShutterButton(recording: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val inner by animateDpAsState(if (recording) 30.dp else 62.dp, label = "inner")
    val corner by animateDpAsState(if (recording) 8.dp else 31.dp, label = "corner")
    val label = if (recording) "Stop" else "Record"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(4.dp, if (enabled) StudioColors.Steel else MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(
            Modifier.size(inner).alpha(if (enabled) 1f else 0.35f).background(MoltenBrush, RoundedCornerShape(corner)),
        )
    }
}

@Composable
internal fun RoundIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(Scrim)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
    }
}

/** The 3-2-1 before a take, large in the middle of the picture. */
@Composable
internal fun CountdownNumber(value: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(140.dp).background(Scrim, CircleShape), contentAlignment = Alignment.Center) {
        Text(value.toString(), style = MaterialTheme.typography.displayLarge, color = Color.White)
    }
}

/** Countdown on (3 s) or off, beside the shutter. */
@Composable
internal fun CountdownToggle(on: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = if (on) "Countdown 3 seconds, tap to turn off" else "Countdown off, tap to turn on"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(Scrim)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Text(
            if (on) "3s" else "Off",
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = if (enabled) 1f else 0.4f),
        )
    }
}

/** Milliseconds since [sinceMs] (`SystemClock.elapsedRealtime()`), updated a few times a second; 0 when null. */
@Composable
internal fun rememberElapsedSince(sinceMs: Long?): Long {
    val elapsed by produceState(0L, sinceMs) {
        if (sinceMs == null) {
            value = 0L
            return@produceState
        }
        while (true) {
            value = SystemClock.elapsedRealtime() - sinceMs
            delay(ELAPSED_TICK_MS)
        }
    }
    return elapsed
}

private const val ELAPSED_TICK_MS = 200L
