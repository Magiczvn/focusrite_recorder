package com.androidrecorder.capture.audio

import android.Manifest
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission

internal class OpenedRecord(
    val record: AudioRecord,
    val sourceUsed: SourceChoice,
    val unprocessedSupported: Boolean,
    val bufferSamples: Int,
)

/** Builds an initialised stereo [AudioRecord] in the configured encoding, pinned to one input device. */
internal object CaptureRecordFactory {
    private const val BUFFER_MULTIPLIER = 8

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun open(audioManager: AudioManager, device: AudioDeviceInfo, config: CaptureConfig): OpenedRecord {
        val channels = CaptureConfig.CHANNEL_COUNT
        val encoding = config.encoding.toAudioFormat()
        val minBytes = AudioRecord.getMinBufferSize(config.sampleRate, AudioFormat.CHANNEL_IN_STEREO, encoding)
        require(minBytes > 0) {
            "platform rejected ${config.sampleRate} Hz stereo ${config.encoding.name} (code $minBytes)"
        }

        val unprocessedSupported =
            audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val candidates = candidateSources(config.source)
        var lastFailure: Throwable? = null
        for (source in candidates) {
            try {
                val record = build(source, encoding, minBytes, config, device)
                val bufferSamples = minBytes / config.encoding.bytesPerSample / channels * channels
                return OpenedRecord(record, source, unprocessedSupported, bufferSamples)
            } catch (e: Exception) {
                lastFailure = e
                CaptureLog.line("source_unavailable", "source" to source, "message" to e.message)
            }
        }
        throw checkNotNull(lastFailure)
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun build(source: SourceChoice, encoding: Int, minBytes: Int, config: CaptureConfig, device: AudioDeviceInfo): AudioRecord {
        val channels = CaptureConfig.CHANNEL_COUNT
        val record = AudioRecord.Builder()
            .setAudioSource(source.toAudioSource())
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(config.sampleRate)
                    .apply {
                        when (config.layout) {
                            ChannelLayout.STEREO -> setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                            ChannelLayout.INDEX -> setChannelIndexMask((1 shl channels) - 1)
                        }
                    }
                    .build(),
            )
            .setBufferSizeInBytes(minBytes * BUFFER_MULTIPLIER)
            .build()
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord failed to initialise" }
            check(record.setPreferredDevice(device)) { "could not set preferred device ${device.describe()}" }
        } catch (e: Throwable) {
            record.release()
            throw e
        }
        return record
    }

    private fun CaptureEncoding.toAudioFormat(): Int = when (this) {
        CaptureEncoding.PCM_16 -> AudioFormat.ENCODING_PCM_16BIT
        CaptureEncoding.FLOAT -> AudioFormat.ENCODING_PCM_FLOAT
        CaptureEncoding.PCM_32 -> AudioFormat.ENCODING_PCM_32BIT
        CaptureEncoding.PCM_24_PACKED -> AudioFormat.ENCODING_PCM_24BIT_PACKED
    }

    /**
     * AUTO tries the raw source first and falls back to the one the CDD requires to be free of AGC
     * and NS. UNPROCESSED is tried even when the platform does not advertise it: the reference phone
     * reports it unsupported, yet routes it to USB with no processing (Phase 05).
     */
    fun candidateSources(choice: SourceChoice): List<SourceChoice> =
        if (choice == SourceChoice.AUTO) listOf(SourceChoice.UNPROCESSED, SourceChoice.VOICE_RECOGNITION) else listOf(choice)

    private fun SourceChoice.toAudioSource(): Int = when (this) {
        SourceChoice.UNPROCESSED -> MediaRecorder.AudioSource.UNPROCESSED
        SourceChoice.VOICE_RECOGNITION -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        SourceChoice.MIC -> MediaRecorder.AudioSource.MIC
        SourceChoice.AUTO -> error("AUTO must be resolved before building AudioRecord")
    }

    fun encodingName(encoding: Int): String = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> "PCM_8BIT"
        AudioFormat.ENCODING_PCM_16BIT -> "PCM_16BIT"
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM_24BIT_PACKED"
        AudioFormat.ENCODING_PCM_32BIT -> "PCM_32BIT"
        AudioFormat.ENCODING_PCM_FLOAT -> "PCM_FLOAT"
        else -> "ENCODING_$encoding"
    }
}
