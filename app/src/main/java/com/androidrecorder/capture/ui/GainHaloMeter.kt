package com.androidrecorder.capture.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SEGMENTS = 24
private const val SEGMENT_DB = -MeterState.FLOOR_DB / SEGMENTS
private const val CLIP_ZONE_DB = -2f
private const val START_DEGREES = 135f
private const val SWEEP_DEGREES = 270f
private const val GAP_DEGREES = 2.5f
private const val LABEL_OFFSET_DEGREES = 5f
private val MAX_SIZE = 320.dp

/** One input's ring: its USB channel, its name, its meter. */
class HaloInput(val channel: Int, val label: String, val meter: ChannelMeter)

/**
 * Level meters drawn as concentric rings of LED segments around [center] (the record button), in the style of
 * the Scarlett Solo 4th Gen gain halos and in the app's molten palette: gold, ember above -6 dBFS, red above -2.
 * The first input is the outer ring. Each ring has its name at its start (bottom left) and its held level at its
 * end (bottom right), both along the ring; a latched clip turns the level red and outlines the ring until the
 * ring is tapped.
 */
@Composable
fun GainHaloMeters(inputs: List<HaloInput>, onClearClip: (Int) -> Unit, modifier: Modifier = Modifier, center: @Composable () -> Unit) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall
    val colors = HaloColors(
        name = MaterialTheme.colorScheme.onSurfaceVariant,
        level = MaterialTheme.colorScheme.onSurface,
        hold = MaterialTheme.colorScheme.onSurface,
    )
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, MAX_SIZE)
        Box(
            Modifier
                .size(side)
                .semantics {
                    contentDescription = inputs.joinToString("; ") { "${it.label} level ${formatDb(it.meter.holdDb)}, ${gainHint(it.meter).text}" }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(inputs.map { it.channel }) {
                        detectTapGestures { tap ->
                            val distance = hypot(tap.x - size.width / 2f, tap.y - size.height / 2f)
                            val rings = ringGeometry(size.width.toFloat(), inputs.size)
                            rings.indexOfFirst { kotlin.math.abs(distance - it.radius) <= it.width }
                                .takeIf { it >= 0 }
                                ?.let { onClearClip(inputs[it].channel) }
                        }
                    },
            ) {
                val rings = ringGeometry(size.minDimension, inputs.size)
                inputs.zip(rings).forEach { (input, ring) -> drawRing(input, ring, colors, measurer, labelStyle) }
            }
            center()
        }
    }
}

private class HaloColors(val name: Color, val level: Color, val hold: Color)

private class Ring(val radius: Float, val width: Float)

/** Outer ring first; rings shrink inwards with a gap that leaves room for their labels. */
private fun ringGeometry(side: Float, count: Int): List<Ring> {
    val width = side * 0.055f
    val outer = side / 2 - width * 1.1f
    return List(count) { Ring(outer - it * width * 2.4f, width) }
}

private fun DrawScope.drawRing(input: HaloInput, ring: Ring, colors: HaloColors, measurer: TextMeasurer, style: TextStyle) {
    val meter = input.meter
    val topLeft = Offset(center.x - ring.radius, center.y - ring.radius)
    val arcSize = Size(ring.radius * 2, ring.radius * 2)
    val segmentSweep = (SWEEP_DEGREES - GAP_DEGREES * (SEGMENTS - 1)) / SEGMENTS
    val holdIndex = segmentIndex(meter.holdDb)
    for (i in 0 until SEGMENTS) {
        val top = MeterState.FLOOR_DB + (i + 1) * SEGMENT_DB
        val lit = meter.levelDb > top - SEGMENT_DB && meter.levelDb > MeterState.FLOOR_DB
        val color = when {
            i == holdIndex && !lit -> colors.hold
            lit -> segmentColor(top)
            top > MeterState.TARGET_LOW_DB && top <= MeterState.TARGET_HIGH_DB -> StudioColors.Gold.copy(alpha = 0.22f)
            else -> StudioColors.MeterUnlit
        }
        drawArc(color, START_DEGREES + i * (segmentSweep + GAP_DEGREES), segmentSweep, false, topLeft, arcSize, style = Stroke(ring.width))
    }
    if (meter.clipLatched) {
        drawCircle(StudioColors.Clip, radius = ring.radius + ring.width * 0.85f, style = Stroke(ring.width * 0.2f))
    }
    val levelText = if (meter.clipLatched) "CLIP" else formatDb(meter.holdDb)
    val levelColor = if (meter.clipLatched) StudioColors.Clip else colors.level
    drawAlongRing(measurer.measure(input.label.uppercase(Locale.ROOT), style.copy(color = colors.name)), ring.radius, START_DEGREES - LABEL_OFFSET_DEGREES, atStart = true)
    drawAlongRing(measurer.measure(levelText, style.copy(color = levelColor)), ring.radius, START_DEGREES + SWEEP_DEGREES + LABEL_OFFSET_DEGREES, atStart = false)
}

/**
 * Draws [layout] in the ring's bottom gap, tangent to the ring at [degrees] and reading left to right: from that
 * point into the gap when [atStart], ending at that point otherwise.
 */
private fun DrawScope.drawAlongRing(layout: androidx.compose.ui.text.TextLayoutResult, radius: Float, degrees: Float, atStart: Boolean) {
    val radians = Math.toRadians(degrees.toDouble())
    val anchor = Offset(center.x + radius * cos(radians).toFloat(), center.y + radius * sin(radians).toFloat())
    val width = layout.size.width.toFloat()
    val height = layout.size.height.toFloat()
    rotate(degrees - 90f, pivot = anchor) {
        drawText(layout, topLeft = Offset(if (atStart) anchor.x else anchor.x - width, anchor.y - height / 2))
    }
}

private fun segmentIndex(db: Float): Int =
    if (db <= MeterState.FLOOR_DB) -1 else ((db - MeterState.FLOOR_DB) / SEGMENT_DB).toInt().coerceIn(0, SEGMENTS - 1)

/** Gold rising to ember towards -6 dBFS (the record button's gradient), ember above, red at the top. */
private fun segmentColor(topDb: Float): Color = when {
    topDb > CLIP_ZONE_DB -> StudioColors.Record
    topDb > MeterState.TARGET_HIGH_DB -> StudioColors.Ember
    else -> lerp(StudioColors.Gold, StudioColors.Ember, ((topDb - MeterState.FLOOR_DB) / (MeterState.TARGET_HIGH_DB - MeterState.FLOOR_DB)) * 0.6f)
}

internal fun formatDb(db: Float): String =
    if (db <= MeterState.FLOOR_DB) "< −60 dB" else String.format(Locale.US, "%.1f dB", (db * 10).roundToInt() / 10f)
