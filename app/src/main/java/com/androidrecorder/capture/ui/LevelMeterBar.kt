package com.androidrecorder.capture.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

private const val SEGMENTS = 40
private const val SEGMENT_DB = -MeterState.FLOOR_DB / SEGMENTS
private const val CLIP_ZONE_DB = -2f
private val SCALE_DB = listOf(-60, -48, -36, -24, -12, -6, 0)

/**
 * An LED-style dBFS meter from [MeterState.FLOOR_DB] to 0: unlit segments in the target band are
 * tinted, the peak-hold segment is drawn bright, and a CLIP lamp latches. Tapping clears the latch.
 */
@Composable
fun LevelMeterBar(label: String, meter: ChannelMeter, onClearClip: () -> Unit, modifier: Modifier = Modifier) {
    val hint = gainHint(meter)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Reset clip lamp", onClick = onClearClip)
            .semantics { contentDescription = "$label level ${formatDb(meter.holdDb)}, ${hint.text}" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(formatDb(meter.holdDb), style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant)
            ClipLamp(meter.clipLatched)
        }
        SegmentStrip(meter)
        Text(
            hint.text,
            style = MaterialTheme.typography.bodySmall,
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
private fun SegmentStrip(meter: ChannelMeter) {
    val holdColor = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val gap = 2.dp.toPx()
        val width = (size.width - gap * (SEGMENTS - 1)) / SEGMENTS
        val radius = CornerRadius(1.5.dp.toPx())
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
            drawRoundRect(color, Offset(i * (width + gap), 0f), Size(width, size.height), radius)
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

@Composable
private fun ClipLamp(latched: Boolean) {
    Surface(
        color = if (latched) StudioColors.Clip else Color.Transparent,
        contentColor = if (latched) Color.White else MaterialTheme.colorScheme.outline,
        shape = MaterialTheme.shapes.small,
        border = if (latched) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text("CLIP", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

/** dBFS labels under the meters, each centred on its position and kept inside the row. */
@Composable
fun MeterScale(modifier: Modifier = Modifier) {
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            SCALE_DB.forEach {
                Text("$it", style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = MaterialTheme.colorScheme.outline)
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        layout(width, placeables.maxOf { it.height }) {
            placeables.forEachIndexed { i, p ->
                val fraction = (SCALE_DB[i] - MeterState.FLOOR_DB) / -MeterState.FLOOR_DB
                p.placeRelative((width * fraction - p.width / 2f).roundToInt().coerceIn(0, width - p.width), 0)
            }
        }
    }
}

private fun formatDb(db: Float): String =
    if (db <= MeterState.FLOOR_DB) "< −60 dB" else String.format(Locale.US, "%.1f dB", (db * 10).roundToInt() / 10f)
