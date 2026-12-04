package com.androidrecorder.capture.ui

import com.androidrecorder.capture.storage.AudioTakeShaper
import java.util.Locale

/** The toast after the Record tab reshaped a take's files (text, isError); null when nothing happened. */
internal fun takeShapeNotice(outcome: AudioTakeShaper.Outcome): Pair<String, Boolean>? {
    if (outcome.failed) {
        val done = describe(outcome)?.let { " $it" } ?: ""
        return "Some files of the take could not be made mono or normalized and were kept as recorded; check them in Library.$done" to true
    }
    return describe(outcome)?.let { it to false }
}

private fun describe(outcome: AudioTakeShaper.Outcome): String? {
    val mono = outcome.monoChannel?.let { "Input ${2 - it} was empty: saved as mono (Input ${it + 1})." }
    val gains = outcome.gainsDb
    val gain = when {
        gains.isEmpty() -> null
        gains.size == 1 -> "Normalized ${formatGain(gains.single())}."
        else -> "Normalized each input (up to ${formatGain(gains.max())})."
    }
    return listOfNotNull(mono, gain).joinToString(" ").ifEmpty { null }
}

private fun formatGain(db: Double): String = String.format(Locale.US, "+%.1f dB", db)
