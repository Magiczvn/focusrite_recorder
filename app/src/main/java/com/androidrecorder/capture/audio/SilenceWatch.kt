package com.androidrecorder.capture.audio

import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.os.Handler
import java.util.concurrent.Executor

/**
 * Reports when the platform starts or stops silencing [record] (a call, or another app with priority
 * took the input). Reads keep succeeding with zeros, so nothing else in the capture would notice.
 * Callbacks run on [handler]'s thread; only changes become [CaptureEvent.Silenced] events.
 */
internal class SilenceWatch(
    private val record: AudioRecord,
    private val handler: Handler,
    private val framesWritten: () -> Long,
    private val onEvent: (CaptureEvent) -> Unit,
) {
    private var silenced = false

    private val callback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            val mine = configs.firstOrNull { it.clientAudioSessionId == record.audioSessionId } ?: return
            if (mine.isClientSilenced == silenced) return
            silenced = mine.isClientSilenced
            onEvent(CaptureEvent.Silenced(silenced, framesWritten()))
        }
    }

    fun register() = record.registerAudioRecordingCallback(Executor { handler.post(it) }, callback)

    fun unregister() = record.unregisterAudioRecordingCallback(callback)
}
