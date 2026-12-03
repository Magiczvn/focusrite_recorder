package com.androidrecorder.capture.ui

import android.content.Context
import android.content.SharedPreferences
import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.CaptureEncoding
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.audio.SourceChoice

/**
 * What the recorder remembers between launches. The rest is fixed: 48 kHz (the HAL rate for apps on
 * the reference phone), 16-bit, source AUTO (UNPROCESSED, falling back to VOICE_RECOGNITION).
 */
data class RecorderSettings(val output: OutputMode = OutputMode.STEREO, val partMinutes: Int? = null) {
    init {
        require(partMinutes == null || partMinutes in PART_CHOICES) { "partMinutes must be one of $PART_CHOICES, was $partMinutes" }
    }

    fun toCaptureConfig(): CaptureConfig = CaptureConfig(
        sampleRate = SAMPLE_RATE,
        source = SourceChoice.AUTO,
        encoding = CaptureEncoding.PCM_16,
        output = output,
        partMinutes = partMinutes,
    )

    companion object {
        const val SAMPLE_RATE = 48_000
        val PART_CHOICES = listOf(30, 60, 120)

        /** Unknown or stale stored values fall back to the defaults instead of failing. */
        fun decode(output: String?, partMinutes: Int): RecorderSettings = RecorderSettings(
            output = OutputMode.entries.firstOrNull { it.name == output } ?: OutputMode.STEREO,
            partMinutes = partMinutes.takeIf { it in PART_CHOICES },
        )
    }
}

/** [RecorderSettings] in SharedPreferences; small enough that DataStore would add nothing. */
class RecorderSettingsStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): RecorderSettings = RecorderSettings.decode(prefs.getString(KEY_OUTPUT, null), prefs.getInt(KEY_PART_MINUTES, 0))

    fun save(settings: RecorderSettings) {
        prefs.edit()
            .putString(KEY_OUTPUT, settings.output.name)
            .putInt(KEY_PART_MINUTES, settings.partMinutes ?: 0)
            .apply()
    }

    private companion object {
        const val FILE = "recorder_settings"
        const val KEY_OUTPUT = "output"
        const val KEY_PART_MINUTES = "part_minutes"
    }
}
