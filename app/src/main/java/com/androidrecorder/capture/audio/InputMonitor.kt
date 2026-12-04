package com.androidrecorder.capture.audio

import android.Manifest
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresPermission
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Levels of a USB input without recording: the same [AudioRecord] a take opens (see [CaptureRecordFactory]),
 * read into a [LevelMeter] and dropped. Blocks that arrive once the platform routes the record to another
 * device (One UI falls back to the built-in mic on unplug) are not metered. One monitor per instance;
 * [start] and [stop] from one thread.
 */
class InputMonitor(private val audioManager: AudioManager) {
    private val lock = Any()
    private var record: AudioRecord? = null
    private var reader: Thread? = null
    private val stopRequested = AtomicBoolean(false)
    private val routedAway = AtomicBoolean(false)
    /** A fresh meter per start, so clip counts start at zero like a take's. */
    @Volatile private var meter = LevelMeter(CaptureConfig.CHANNEL_COUNT)

    val isRunning: Boolean get() = reader?.isAlive == true

    /** Opens and starts the record; throws if the platform refuses it (nothing stays open then). */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(device: AudioDeviceInfo) {
        check(!isRunning) { "the monitor is already running" }
        val opened = CaptureRecordFactory.open(audioManager, device, MONITOR_CONFIG)
        val next = opened.record
        try {
            stopRequested.set(false)
            routedAway.set(false)
            meter = LevelMeter(CaptureConfig.CHANNEL_COUNT)
            next.addOnRoutingChangedListener(
                AudioRouting.OnRoutingChangedListener { routing ->
                    val routed = routing.routedDevice
                    if (routed != null && routed.id != device.id) routedAway.set(true)
                },
                Handler(Looper.getMainLooper()),
            )
            next.startRecording()
            check(next.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "AudioRecord did not start recording" }
            next.routedDevice?.let { if (it.id != device.id) routedAway.set(true) }
            synchronized(lock) { record = next }
            reader = thread(name = "input-monitor") { readLoop(next, opened.bufferSamples) }
        } catch (e: Throwable) {
            next.release()
            throw e
        }
    }

    /** Peaks since the last call and cumulative clip counts; zero once the input was routed away. */
    fun snapshot(): LevelSnapshot = meter.snapshot()

    /** Stops reading and releases the record; returns once the reader has exited (or after [timeoutMs]). */
    fun stop(timeoutMs: Long = 500) {
        stopRequested.set(true)
        // Stopping the record makes a blocked read return.
        synchronized(lock) { record?.let { runCatching { it.stop() } } }
        reader?.join(timeoutMs)
        reader = null
    }

    private fun readLoop(record: AudioRecord, bufferSamples: Int) {
        val buffer = ShortArray(bufferSamples)
        try {
            while (!stopRequested.get()) {
                val count = record.read(buffer, 0, buffer.size)
                when {
                    count > 0 -> if (!routedAway.get()) meter.process(buffer, count)
                    count == 0 -> Unit
                    else -> {
                        if (!stopRequested.get()) CaptureLog.line("monitor_read_failed", "code" to count)
                        break
                    }
                }
            }
        } finally {
            synchronized(lock) {
                this.record = null
                record.release()
            }
        }
    }

    private companion object {
        val MONITOR_CONFIG = CaptureConfig(sampleRate = 48_000, source = SourceChoice.AUTO, encoding = CaptureEncoding.PCM_16)
    }
}
