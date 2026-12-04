package com.androidrecorder.capture.ui

import android.Manifest
import android.content.Context
import android.media.AudioManager
import androidx.annotation.RequiresPermission
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.InputMonitor
import com.androidrecorder.capture.audio.UsbInputDevices
import com.androidrecorder.capture.service.CaptureMetrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Meters a USB input while nothing records, for setting the gain: [watch] keeps one [InputMonitor] on the
 * given device and hands its levels to [onLevels] every [TICK_MS]. Main thread only.
 */
class LiveMeter(context: Context, private val scope: CoroutineScope, private val onLevels: (CaptureMetrics) -> Unit) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val inputs = UsbInputDevices(audioManager)
    private val monitor = InputMonitor(audioManager)
    private var deviceId: Int? = null
    private var ticker: Job? = null

    /** Meters [id] (null: stop and release the input). Does nothing if it already meters [id]. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun watch(id: Int?) {
        if (id == null && deviceId == null) return
        if (id != null && isWatching(id)) return
        stop()
        val device = id?.let(inputs::find) ?: return
        try {
            monitor.start(device)
        } catch (e: Exception) {
            CaptureLog.line("monitor_start_failed", "deviceId" to id, "cause" to e.javaClass.simpleName, "detail" to e.message)
            return
        }
        deviceId = id
        CaptureLog.line("monitor_started", "deviceId" to id)
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val levels = monitor.snapshot()
                onLevels(CaptureMetrics(peaks = levels.peaks, clipCounts = levels.clipCounts))
            }
        }
    }

    fun isWatching(id: Int): Boolean = deviceId == id && monitor.isRunning

    fun stop() {
        ticker?.cancel()
        ticker = null
        if (deviceId != null) {
            monitor.stop()
            CaptureLog.line("monitor_stopped", "deviceId" to deviceId)
        }
        deviceId = null
    }

    private companion object {
        const val TICK_MS = 100L
    }
}
