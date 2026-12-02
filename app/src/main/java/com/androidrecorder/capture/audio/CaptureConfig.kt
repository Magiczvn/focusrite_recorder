package com.androidrecorder.capture.audio

enum class SourceChoice { AUTO, UNPROCESSED, VOICE_RECOGNITION, MIC }

/**
 * What the tester asks for. The harness always captures [CHANNEL_COUNT] channels: asking the
 * framework for mono from a 2-input interface would downmix both inputs into one.
 */
data class CaptureConfig(
    val sampleRate: Int,
    val source: SourceChoice = SourceChoice.AUTO,
) {
    init {
        require(sampleRate in SUPPORTED_RATES) { "unsupported sample rate $sampleRate, expected one of $SUPPORTED_RATES" }
    }

    companion object {
        const val CHANNEL_COUNT = 2
        val SUPPORTED_RATES = listOf(44_100, 48_000, 96_000, 192_000)
    }
}
