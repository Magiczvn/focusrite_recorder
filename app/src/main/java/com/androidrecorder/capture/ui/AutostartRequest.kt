package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.CaptureEncoding
import com.androidrecorder.capture.audio.ChannelLayout
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.audio.SourceChoice

/**
 * A timed capture requested through launch-intent extras, for driving the measurement matrix from adb:
 *
 * `adb shell am start -n com.androidrecorder.capture/.MainActivity --ez autostart true --ei rate 48000 --es source unprocessed --ei seconds 10`
 *
 * Optional: `--ei deviceId <id>`, `--es encoding pcm_16|float|pcm_32|pcm_24_packed` (default pcm_16),
 * `--es layout stereo|index` (default stereo), `--es output stereo|split|both` (default stereo),
 * `--ei partMinutes <1..1440>` (default: rotate only at the WAV size limit).
 *
 * Honoured only in debug builds. The launcher activity is exported, so in a release build any app
 * could otherwise start a recording.
 */
sealed interface AutostartRequest {
    data object None : AutostartRequest

    data class Rejected(val reason: String) : AutostartRequest

    data class Valid(
        val sampleRate: Int,
        val source: SourceChoice,
        val seconds: Int,
        val deviceId: Int?,
        val encoding: CaptureEncoding = CaptureEncoding.PCM_16,
        val layout: ChannelLayout = ChannelLayout.STEREO,
        val output: OutputMode = OutputMode.STEREO,
        val partMinutes: Int? = null,
    ) : AutostartRequest

    companion object {
        const val EXTRA_AUTOSTART = "autostart"
        const val EXTRA_RATE = "rate"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_SECONDS = "seconds"
        const val EXTRA_DEVICE_ID = "deviceId"
        const val EXTRA_ENCODING = "encoding"
        const val EXTRA_LAYOUT = "layout"
        const val EXTRA_OUTPUT = "output"
        const val EXTRA_PART_MINUTES = "partMinutes"
        const val MAX_SECONDS = 600

        /** Absent extras are passed as null. Type mismatches arrive as the getter's default (0 or null). */
        fun parse(
            isDebugBuild: Boolean,
            autostart: Boolean,
            rate: Int?,
            source: String?,
            seconds: Int?,
            deviceId: Int?,
            encoding: String? = null,
            layout: String? = null,
            output: String? = null,
            partMinutes: Int? = null,
        ): AutostartRequest {
            if (!isDebugBuild || !autostart) return None
            if (rate == null || rate !in CaptureConfig.SUPPORTED_RATES) {
                return Rejected("rate must be an int extra (--ei) in ${CaptureConfig.SUPPORTED_RATES}, was $rate")
            }
            if (seconds == null || seconds !in 1..MAX_SECONDS) {
                return Rejected("seconds must be an int extra (--ei) in 1..$MAX_SECONDS, was $seconds")
            }
            val sourceChoice = if (source == null) {
                SourceChoice.AUTO
            } else {
                SourceChoice.entries.firstOrNull { it.name.equals(source.trim(), ignoreCase = true) }
                    ?: return Rejected("source must be one of ${SourceChoice.entries.map { it.name.lowercase() }}, was \"$source\"")
            }
            val encodingChoice = enumExtra(encoding, CaptureEncoding.PCM_16)
                ?: return Rejected("encoding must be one of ${CaptureEncoding.entries.map { it.name.lowercase() }}, was \"$encoding\"")
            val layoutChoice = enumExtra(layout, ChannelLayout.STEREO)
                ?: return Rejected("layout must be one of ${ChannelLayout.entries.map { it.name.lowercase() }}, was \"$layout\"")
            val outputChoice = enumExtra(output, OutputMode.STEREO)
                ?: return Rejected("output must be one of ${OutputMode.entries.map { it.name.lowercase() }}, was \"$output\"")
            if (partMinutes != null && partMinutes !in CaptureConfig.PART_MINUTES_RANGE) {
                return Rejected("partMinutes must be an int extra (--ei) in ${CaptureConfig.PART_MINUTES_RANGE}, was $partMinutes")
            }
            return Valid(rate, sourceChoice, seconds, deviceId, encodingChoice, layoutChoice, outputChoice, partMinutes)
        }

        /** Absent means [default]; an unknown name means null. */
        private inline fun <reified E : Enum<E>> enumExtra(value: String?, default: E): E? =
            if (value == null) default else enumValues<E>().firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
    }
}
