package com.androidrecorder.capture.ui

import android.content.Context
import android.content.SharedPreferences
import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.CaptureEncoding
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.audio.SourceChoice

/** Which Scarlett input a take keeps: [channel] is its USB channel (0-based), null for both. */
enum class InputChoice(val channel: Int?, val output: OutputMode?) {
    INST(0, OutputMode.INST),
    MIC(1, OutputMode.MIC),
    BOTH(null, null),
}

/**
 * What the recorder remembers between launches. The rest is fixed: 48 kHz (the HAL rate for apps on
 * the reference phone), 16-bit, source AUTO (UNPROCESSED, falling back to VOICE_RECOGNITION).
 * [output] is the file layout used when [input] is BOTH; one input is always one mono file. [normalize]
 * raises every take to a -1 dBFS peak after it stops (audio and video; see PeakNormalizer).
 */
data class RecorderSettings(
    val input: InputChoice = InputChoice.BOTH,
    val output: OutputMode = OutputMode.STEREO,
    val partMinutes: Int? = null,
    val normalize: Boolean = false,
) {
    init {
        require(output in LAYOUTS) { "output must be one of $LAYOUTS, was $output" }
        require(partMinutes == null || partMinutes in PART_CHOICES) { "partMinutes must be one of $PART_CHOICES, was $partMinutes" }
    }

    fun toCaptureConfig(): CaptureConfig = CaptureConfig(
        sampleRate = SAMPLE_RATE,
        source = SourceChoice.AUTO,
        encoding = CaptureEncoding.PCM_16,
        output = input.output ?: output,
        partMinutes = partMinutes,
    )

    companion object {
        const val SAMPLE_RATE = 48_000
        val PART_CHOICES = listOf(30, 60, 120)

        /** The file layouts offered when both inputs are kept. */
        val LAYOUTS = listOf(OutputMode.STEREO, OutputMode.SPLIT, OutputMode.BOTH)

        /** Unknown or stale stored values fall back to the defaults instead of failing. */
        fun decode(input: String?, output: String?, partMinutes: Int, normalize: Boolean = false): RecorderSettings = RecorderSettings(
            input = InputChoice.entries.firstOrNull { it.name == input } ?: InputChoice.BOTH,
            output = LAYOUTS.firstOrNull { it.name == output } ?: OutputMode.STEREO,
            partMinutes = partMinutes.takeIf { it in PART_CHOICES },
            normalize = normalize,
        )
    }
}

/** [RecorderSettings] in SharedPreferences; small enough that DataStore would add nothing. */
class RecorderSettingsStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): RecorderSettings = RecorderSettings.decode(
        prefs.getString(KEY_INPUT, null),
        prefs.getString(KEY_OUTPUT, null),
        prefs.getInt(KEY_PART_MINUTES, 0),
        prefs.getBoolean(KEY_NORMALIZE, false),
    )

    fun save(settings: RecorderSettings) {
        prefs.edit()
            .putString(KEY_INPUT, settings.input.name)
            .putString(KEY_OUTPUT, settings.output.name)
            .putInt(KEY_PART_MINUTES, settings.partMinutes ?: 0)
            .putBoolean(KEY_NORMALIZE, settings.normalize)
            .apply()
    }

    private companion object {
        const val FILE = "recorder_settings"
        const val KEY_INPUT = "input"
        const val KEY_OUTPUT = "output"
        const val KEY_PART_MINUTES = "part_minutes"
        const val KEY_NORMALIZE = "normalize"
    }
}
