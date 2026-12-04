package com.androidrecorder.capture.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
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
/** Unlit target-band segments: 3.0:1 against unlit ones and 3.6:1 against the panel, so the band reads without a signal. */
private const val TARGET_BAND_ALPHA = 0.5f
private val RING_WIDTH = 30.dp
/** Between neighbouring rings: enough for each ring's labels in the bottom gap not to touch. */
private val RING_SPACING = 15.dp
/** Centre of the innermost ring: just outside the record button's disc. */
private val RING_FIRST_RADIUS = RECORD_DISC_SIZE / 2 + 15.dp + RING_WIDTH / 2
/** Room outside the outer ring for the clip outline. */
private val RING_MARGIN = 8.dp
private val CLIP_OUTLINE_GAP = 3.dp
private val CLIP_OUTLINE_WIDTH = 3.dp
/** Between a ring's last segment and its label. */
private val LABEL_GAP = 3.dp

/** One input's ring: its USB channel, its name, its meter. */
class HaloInput(val channel: Int, val label: String, val meter: ChannelMeter)

/**
 * Level meters drawn as concentric rings of LED segments around [center] (the record button), in the style of
 * the Scarlett Solo 4th Gen gain halos and in the app's molten palette: gold, ember above -6 dBFS, red above -2.
 * The first input is the outer ring. Each ring has its name at its start (bottom left) and its held level at its
 * end (bottom right), both across the ring; a latched clip turns the level red and outlines the ring until the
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
    val side = RING_FIRST_RADIUS * 2 + (RING_WIDTH + RING_SPACING) * 2 * (inputs.size - 1) + RING_WIDTH + RING_MARGIN * 2
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(side)
                .semantics {
                    contentDescription = inputs.joinToString("; ") { "${it.label} level ${formatDb(it.meter.holdDb)}, ${gainHint(it.meter).text}" }
                    customActions = inputs.filter { it.meter.clipLatched }.map {
                        CustomAccessibilityAction("Reset clip on ${it.label}") { onClearClip(it.channel); true }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(inputs.map { it.channel }) {
                        detectTapGestures { tap ->
                            val distance = hypot(tap.x - size.width / 2f, tap.y - size.height / 2f)
                            ringGeometry(inputs.size)
                                .indexOfFirst { kotlin.math.abs(distance - it.radius) <= (it.width + RING_SPACING.toPx()) / 2 }
                                .takeIf { it >= 0 }
                                ?.let { onClearClip(inputs[it].channel) }
                        }
                    },
            ) {
                inputs.zip(ringGeometry(inputs.size)).forEach { (input, ring) -> drawRing(input, ring, colors, measurer, labelStyle) }
            }
            center()
        }
    }
}

private class HaloColors(val name: Color, val level: Color, val hold: Color)

private class Ring(val radius: Float, val width: Float)

/** Outer ring first; the innermost ring hugs the record button, the others step outwards. */
private fun Density.ringGeometry(count: Int): List<Ring> {
    val step = (RING_WIDTH + RING_SPACING).toPx()
    val inner = RING_FIRST_RADIUS.toPx()
    return List(count) { Ring(inner + (count - 1 - it) * step, RING_WIDTH.toPx()) }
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
            top > MeterState.TARGET_LOW_DB && top <= MeterState.TARGET_HIGH_DB -> StudioColors.Gold.copy(alpha = TARGET_BAND_ALPHA)
            else -> StudioColors.MeterUnlit
        }
        drawArc(color, START_DEGREES + i * (segmentSweep + GAP_DEGREES), segmentSweep, false, topLeft, arcSize, style = Stroke(ring.width))
    }
    if (meter.clipLatched) {
        drawCircle(StudioColors.Clip, radius = ring.radius + ring.width / 2 + CLIP_OUTLINE_GAP.toPx(), style = Stroke(CLIP_OUTLINE_WIDTH.toPx()))
    }
    val levelText = if (meter.clipLatched) "CLIP" else ringLevel(meter.holdDb)
    val levelColor = if (meter.clipLatched) StudioColors.Clip else colors.level
    drawAcrossRing(measurer.measure(input.label.uppercase(Locale.ROOT), style.copy(color = colors.name)), ring.radius, START_DEGREES, atStart = true)
    drawAcrossRing(measurer.measure(levelText, style.copy(color = levelColor)), ring.radius, START_DEGREES + SWEEP_DEGREES, atStart = false)
}

/**
 * Draws [layout] across the ring just past its end at [endDegrees], in the bottom gap, centred on the ring and
 * running along its radius: the start label reads towards the centre, the end label away from it, so both read
 * left to right.
 */
private fun DrawScope.drawAcrossRing(layout: TextLayoutResult, radius: Float, endDegrees: Float, atStart: Boolean) {
    val width = layout.size.width.toFloat()
    val height = layout.size.height.toFloat()
    val offsetDegrees = Math.toDegrees(((height / 2 + LABEL_GAP.toPx()) / radius).toDouble()).toFloat()
    val degrees = if (atStart) endDegrees - offsetDegrees else endDegrees + offsetDegrees
    val radians = Math.toRadians(degrees.toDouble())
    val anchor = Offset(center.x + radius * cos(radians).toFloat(), center.y + radius * sin(radians).toFloat())
    rotate(if (atStart) degrees + 180f else degrees, pivot = anchor) {
        drawText(layout, topLeft = Offset(anchor.x - width / 2, anchor.y - height / 2))
    }
}

/** The held level on the ring, without the unit to fit across it; the full value is in the semantics. */
private fun ringLevel(db: Float): String =
    if (db <= MeterState.FLOOR_DB) "< −60" else String.format(Locale.US, "%.1f", (db * 10).roundToInt() / 10f).replace('-', '−')

private fun segmentIndex(db: Float): Int =
    if (db <= MeterState.FLOOR_DB) -1 else ((db - MeterState.FLOOR_DB) / SEGMENT_DB).toInt().coerceIn(0, SEGMENTS - 1)

/** Gold rising to ember towards -6 dBFS (the record button's gradient), ember above, red at the top. */
private fun segmentColor(topDb: Float): Color = when {
    topDb > CLIP_ZONE_DB -> StudioColors.Record
    topDb > MeterState.TARGET_HIGH_DB -> StudioColors.Ember
    else -> lerp(StudioColors.Gold, StudioColors.Ember, ((topDb - MeterState.FLOOR_DB) / (MeterState.TARGET_HIGH_DB - MeterState.FLOOR_DB)) * 0.6f)
}

internal fun formatDb(db: Float): String =
    if (db <= MeterState.FLOOR_DB) "< −60 dB" else String.format(Locale.US, "%.1f dB", (db * 10).roundToInt() / 10f).replace('-', '−')
