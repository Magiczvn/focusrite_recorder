package com.androidrecorder.capture.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

private const val SEGMENTS = 24
private const val SEGMENT_DB = -MeterState.FLOOR_DB / SEGMENTS
private const val CLIP_ZONE_DB = -2f
private const val START_DEGREES = 135f
private const val SWEEP_DEGREES = 270f
private const val GAP_DEGREES = 2.5f
private val LARGE_DIAMETER = 180.dp

/**
 * A dBFS meter drawn as a ring of LED segments around the level, like the gain halos of the Scarlett
 * Solo 4th Gen: green, amber near the top, red at the top. Unlit segments in the target band are tinted,
 * the peak-hold segment is bright, and a clip latches a red outer ring until the meter is tapped.
 */
@Composable
fun GainHaloMeter(label: String, meter: ChannelMeter, onClearClip: () -> Unit, diameter: Dp, modifier: Modifier = Modifier) {
    val hint = gainHint(meter)
    Column(
        modifier = modifier
            .clickable(onClickLabel = "Reset clip lamp", onClick = onClearClip)
            .semantics { contentDescription = "$label level ${formatDb(meter.holdDb)}, ${hint.text}" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
            HaloRing(meter, Modifier.size(diameter))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label.uppercase(Locale.ROOT), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val levelStyle = if (diameter >= LARGE_DIAMETER) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium
                Text(formatDb(meter.holdDb), style = levelStyle.merge(TabularNumbers))
                Text(
                    "CLIP",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (meter.clipLatched) StudioColors.Clip else MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }
        Text(
            hint.text,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = when (hint) {
                GainHint.GOOD -> StudioColors.Signal
                GainHint.HOT -> StudioColors.Hot
                GainHint.CLIPPED -> StudioColors.Clip
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun HaloRing(meter: ChannelMeter, modifier: Modifier) {
    val holdColor = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        val ringWidth = size.minDimension * 0.09f
        val clipWidth = size.minDimension * 0.025f
        val inset = clipWidth * 2 + ringWidth / 2
        val ringSize = Size(size.width - inset * 2, size.height - inset * 2)
        val segmentSweep = (SWEEP_DEGREES - GAP_DEGREES * (SEGMENTS - 1)) / SEGMENTS
        val holdIndex = segmentIndex(meter.holdDb)
        for (i in 0 until SEGMENTS) {
            val top = MeterState.FLOOR_DB + (i + 1) * SEGMENT_DB
            val lit = meter.levelDb > top - SEGMENT_DB && meter.levelDb > MeterState.FLOOR_DB
            val color = when {
                i == holdIndex && !lit -> holdColor
                lit -> segmentColor(top)
                top > MeterState.TARGET_LOW_DB && top <= MeterState.TARGET_HIGH_DB -> StudioColors.Signal.copy(alpha = 0.22f)
                else -> StudioColors.MeterUnlit
            }
            drawArc(
                color = color,
                startAngle = START_DEGREES + i * (segmentSweep + GAP_DEGREES),
                sweepAngle = segmentSweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = ringSize,
                style = Stroke(width = ringWidth),
            )
        }
        if (meter.clipLatched) {
            drawCircle(StudioColors.Clip, radius = size.minDimension / 2 - clipWidth / 2, style = Stroke(width = clipWidth))
        }
    }
}

private fun segmentIndex(db: Float): Int =
    if (db <= MeterState.FLOOR_DB) -1 else ((db - MeterState.FLOOR_DB) / SEGMENT_DB).toInt().coerceIn(0, SEGMENTS - 1)

private fun segmentColor(topDb: Float): Color = when {
    topDb > CLIP_ZONE_DB -> StudioColors.Clip
    topDb > MeterState.TARGET_HIGH_DB -> StudioColors.Hot
    else -> StudioColors.Signal
}

private fun formatDb(db: Float): String =
    if (db <= MeterState.FLOOR_DB) "< −60 dB" else String.format(Locale.US, "%.1f dB", (db * 10).roundToInt() / 10f)
