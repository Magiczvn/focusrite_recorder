package com.androidrecorder.capture.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

private val TargetBand = Color(0x3343A047)
private val LevelGreen = Color(0xFF43A047)
private val LevelAmber = Color(0xFFFFB300)
private val ClipRed = Color(0xFFE53935)

/**
 * A horizontal dBFS meter from [MeterState.FLOOR_DB] to 0 with the target band shaded, a peak-hold
 * tick and a clip lamp. Tapping the meter clears a latched clip.
 */
@Composable
fun LevelMeterBar(label: String, meter: ChannelMeter, onClearClip: () -> Unit, modifier: Modifier = Modifier) {
    val hint = gainHint(meter)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClearClip)
            .semantics { contentDescription = "$label level ${formatDb(meter.holdDb)}, ${hint.text}" },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(formatDb(meter.holdDb), fontFamily = FontFamily.Monospace)
            Text(
                if (meter.clipLatched) "CLIP" else "clip",
                color = if (meter.clipLatched) ClipRed else MaterialTheme.colorScheme.outline,
                fontWeight = if (meter.clipLatched) FontWeight.Bold else FontWeight.Normal,
            )
        }
        val track = MaterialTheme.colorScheme.surfaceVariant
        val holdColor = MaterialTheme.colorScheme.onSurface
        Canvas(Modifier.fillMaxWidth().height(20.dp)) {
            fun x(db: Float) = size.width * ((db - MeterState.FLOOR_DB) / -MeterState.FLOOR_DB).coerceIn(0f, 1f)
            drawRect(track)
            drawRect(TargetBand, Offset(x(MeterState.TARGET_LOW_DB), 0f), Size(x(MeterState.TARGET_HIGH_DB) - x(MeterState.TARGET_LOW_DB), size.height))
            val levelColor = when {
                meter.levelDb > MeterState.TARGET_HIGH_DB -> LevelAmber
                else -> LevelGreen
            }
            drawRect(levelColor, size = Size(x(meter.levelDb), size.height))
            if (meter.holdDb > MeterState.FLOOR_DB) {
                drawRect(holdColor, Offset(x(meter.holdDb) - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
            }
            if (meter.clipLatched) drawRect(ClipRed, Offset(size.width - 6.dp.toPx(), 0f), Size(6.dp.toPx(), size.height))
        }
        Text(hint.text, style = MaterialTheme.typography.bodySmall, color = if (hint == GainHint.GOOD) LevelGreen else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatDb(db: Float): String =
    if (db <= MeterState.FLOOR_DB) "< -60 dBFS" else String.format(Locale.US, "%6.1f dBFS", (db * 10).roundToInt() / 10f)
