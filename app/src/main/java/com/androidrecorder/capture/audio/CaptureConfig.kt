package com.androidrecorder.capture.audio

enum class SourceChoice { AUTO, UNPROCESSED, VOICE_RECOGNITION, MIC }

/**
 * The encoding the app asks [android.media.AudioRecord] for. PCM_16 is written as 16-bit WAV,
 * bit-exact to what the HAL delivers on the reference phone (Phase 05). The others are diagnostics
 * variables: written as float32, integer encodings converted per block.
 */
enum class CaptureEncoding(val bytesPerSample: Int, val fileFormat: SampleFormat) {
    PCM_16(2, SampleFormat.PCM_16),
    FLOAT(4, SampleFormat.FLOAT_32),
    PCM_32(4, SampleFormat.FLOAT_32),
    PCM_24_PACKED(3, SampleFormat.FLOAT_32),
}

/**
 * How the two channels are requested. STEREO is the positional mask (front left/right); INDEX is a
 * channel index mask for inputs 1 and 2, which some input mix ports accept and others do not.
 */
enum class ChannelLayout { STEREO, INDEX }

/** One file of a capture: [suffix] null is the session name itself; [sourceChannel] null keeps both channels. */
data class OutputFile(val suffix: String?, val sourceChannel: Int?)

/**
 * Which files a capture writes. The capture itself is always stereo; SPLIT writes each Scarlett
 * input as its own mono file, BOTH adds those to the stereo file, INST and MIC write one input
 * alone. On the Scarlett Solo 4th Gen USB channel 1 is Input 1 (instrument/line jack) and
 * channel 2 is Input 2 (XLR mic).
 */
enum class OutputMode(val files: List<OutputFile>) {
    STEREO(listOf(STEREO_FILE)),
    SPLIT(listOf(INST_FILE, MIC_FILE)),
    BOTH(listOf(STEREO_FILE, INST_FILE, MIC_FILE)),
    INST(listOf(INST_FILE)),
    MIC(listOf(MIC_FILE)),
}

private val STEREO_FILE = OutputFile(suffix = null, sourceChannel = null)
private val INST_FILE = OutputFile(suffix = "inst", sourceChannel = 0)
private val MIC_FILE = OutputFile(suffix = "mic", sourceChannel = 1)

/**
 * What the tester asks for. The harness always captures [CHANNEL_COUNT] channels: asking the
 * framework for mono from a 2-input interface would downmix both inputs into one.
 */
data class CaptureConfig(
    val sampleRate: Int,
    val source: SourceChoice = SourceChoice.AUTO,
    val encoding: CaptureEncoding = CaptureEncoding.PCM_16,
    val layout: ChannelLayout = ChannelLayout.STEREO,
    val output: OutputMode = OutputMode.STEREO,
    /** Start a new set of files every this many minutes; null rotates only at the WAV size limit. */
    val partMinutes: Int? = null,
) {
    init {
        require(sampleRate in SUPPORTED_RATES) { "unsupported sample rate $sampleRate, expected one of $SUPPORTED_RATES" }
        require(partMinutes == null || partMinutes in PART_MINUTES_RANGE) { "partMinutes must be in $PART_MINUTES_RANGE, was $partMinutes" }
    }

    val partFrames: Long? get() = partMinutes?.let { it * 60L * sampleRate }

    companion object {
        const val CHANNEL_COUNT = 2
        val SUPPORTED_RATES = listOf(44_100, 48_000, 96_000, 192_000)
        val PART_MINUTES_RANGE = 1..24 * 60
    }
}
