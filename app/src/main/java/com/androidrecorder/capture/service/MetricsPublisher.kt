package com.androidrecorder.capture.service

import android.os.Handler
import com.androidrecorder.capture.audio.LevelMeter
import com.androidrecorder.capture.audio.WavFloatWriter

/** Polls the meter and writer of the running capture into [CaptureState] on the main thread. */
internal class MetricsPublisher(private val handler: Handler) {
    private var writer: WavFloatWriter? = null
    private var meter: LevelMeter? = null

    private val ticker = object : Runnable {
        override fun run() {
            publish()
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    fun start(writer: WavFloatWriter, meter: LevelMeter) {
        stop()
        this.writer = writer
        this.meter = meter
        CaptureState.setMetrics(CaptureMetrics())
        handler.postDelayed(ticker, INTERVAL_MS)
    }

    /** Publishes the final values once, then detaches from the capture. */
    fun stop() {
        handler.removeCallbacks(ticker)
        publish()
        writer = null
        meter = null
    }

    private fun publish() {
        val currentWriter = writer ?: return
        val levels = meter?.snapshot() ?: return
        CaptureState.setMetrics(
            CaptureMetrics(levels.peaks, levels.clipCounts, currentWriter.framesWritten, currentWriter.droppedBlocks),
        )
    }

    private companion object {
        const val INTERVAL_MS = 100L
    }
}
