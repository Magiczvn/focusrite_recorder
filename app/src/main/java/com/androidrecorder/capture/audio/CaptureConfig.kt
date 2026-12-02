package com.androidrecorder.capture.audio

enum class SourceChoice { AUTO, UNPROCESSED, VOICE_RECOGNITION, MIC }

/**
 * The encoding the app asks [android.media.AudioRecord] for. The file is float32 in every case;
 * integer encodings are converted per block. The choice matters because audio policy picks the
 * input mix port (and so the HAL format) from the requested encoding.
 */
enum class CaptureEncoding(val bytesPerSample: Int) {
    FLOAT(4),
    PCM_32(4),
    PCM_24_PACKED(3),
}

/**
 * How the two channels are requested. STEREO is the positional mask (front left/right); INDEX is a
 * channel index mask for inputs 1 and 2, which some input mix ports accept and others do not.
 */
enum class ChannelLayout { STEREO, INDEX }

/**
 * What the tester asks for. The harness always captures [CHANNEL_COUNT] channels: asking the
 * framework for mono from a 2-input interface would downmix both inputs into one.
 */
data class CaptureConfig(
    val sampleRate: Int,
    val source: SourceChoice = SourceChoice.AUTO,
    val encoding: CaptureEncoding = CaptureEncoding.FLOAT,
    val layout: ChannelLayout = ChannelLayout.STEREO,
) {
    init {
        require(sampleRate in SUPPORTED_RATES) { "unsupported sample rate $sampleRate, expected one of $SUPPORTED_RATES" }
    }

    companion object {
        const val CHANNEL_COUNT = 2
        val SUPPORTED_RATES = listOf(44_100, 48_000, 96_000, 192_000)
    }
}
