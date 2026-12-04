package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.LevelMeter
import com.androidrecorder.capture.service.CaptureMetrics

/** One meter as drawn: [levelDb] falls smoothly, [holdDb] holds the highest peak for [MeterState.HOLD_MS]. */
data class ChannelMeter(
    val levelDb: Float = MeterState.FLOOR_DB,
    val holdDb: Float = MeterState.FLOOR_DB,
    val holdUntilMs: Long = 0,
    val clipLatched: Boolean = false,
    val clipCount: Long = 0,
)

/**
 * Display state of the level meters, built from [CaptureMetrics] polls (one peak per ~100 ms).
 * Peak hold and the clip latch live here, not in the capture: they are only about what the user sees.
 */
data class MeterState(val channels: List<ChannelMeter> = List(2) { ChannelMeter() }, val lastUpdateMs: Long = 0) {

    fun update(metrics: CaptureMetrics, nowMs: Long): MeterState {
        val elapsedS = if (lastUpdateMs == 0L) 0f else (nowMs - lastUpdateMs).coerceAtLeast(0) / 1000f
        val next = channels.mapIndexed { i, meter ->
            val peakDb = metrics.peaks.getOrNull(i)?.let(::toMeterDb) ?: FLOOR_DB
            val clips = metrics.clipCounts.getOrNull(i) ?: 0
            val level = maxOf(peakDb, meter.levelDb - FALL_DB_PER_S * elapsedS).coerceAtLeast(FLOOR_DB)
            val holdExpired = nowMs >= meter.holdUntilMs
            meter.copy(
                levelDb = level,
                holdDb = if (peakDb >= meter.holdDb || holdExpired) peakDb else meter.holdDb,
                holdUntilMs = if (peakDb >= meter.holdDb || holdExpired) nowMs + HOLD_MS else meter.holdUntilMs,
                // Counts are per capture: start each capture from a fresh MeterState.
                clipLatched = meter.clipLatched || clips > meter.clipCount,
                clipCount = clips,
            )
        }
        return MeterState(next, nowMs)
    }

    fun clearClip(channel: Int): MeterState =
        copy(channels = channels.mapIndexed { i, m -> if (i == channel) m.copy(clipLatched = false) else m })

    /** Levels back to the floor; a latched clip stays until the user clears it. */
    fun idle(): MeterState = copy(channels = channels.map { ChannelMeter(clipLatched = it.clipLatched) }, lastUpdateMs = 0)

    companion object {
        const val FLOOR_DB = -60f
        const val TARGET_LOW_DB = -12f
        const val TARGET_HIGH_DB = -6f
        /**
         * At or below this held peak the input is only room or preamp noise, so no gain advice yet. The idle
         * Scarlett mic input held -48 to -55 dBFS with nobody playing (S22, 2026-12-04); a quiet voice reached -34.
         */
        const val QUIET_DB = -45f
        const val HOLD_MS = 2_000L
        const val FALL_DB_PER_S = 20f

        fun toMeterDb(linear: Float): Float = LevelMeter.toDbfs(linear).coerceIn(FLOOR_DB, 0f)
    }
}

enum class GainHint(val text: String) {
    CLIPPED("Clipped: lower the gain"),
    HOT("Hot: lower the gain a little"),
    GOOD("Good level"),
    LOW("Low: raise the gain"),
    QUIET("Quiet: play or sing to set the gain"),
    SILENT("No signal"),
}

/** Gain advice from the held peak, aiming at peaks between -12 and -6 dBFS for 16-bit recording; noise alone gets none. */
fun gainHint(meter: ChannelMeter): GainHint = when {
    meter.clipLatched -> GainHint.CLIPPED
    meter.holdDb > MeterState.TARGET_HIGH_DB -> GainHint.HOT
    meter.holdDb >= MeterState.TARGET_LOW_DB -> GainHint.GOOD
    meter.holdDb > MeterState.QUIET_DB -> GainHint.LOW
    meter.holdDb > MeterState.FLOOR_DB -> GainHint.QUIET
    else -> GainHint.SILENT
}
