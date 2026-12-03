package com.androidrecorder.capture.service

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.RequiresPermission
import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.CaptureEvent
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.LevelMeter
import com.androidrecorder.capture.audio.UsbCaptureEngine
import com.androidrecorder.capture.audio.UsbInputDevice
import com.androidrecorder.capture.audio.UsbInputDevices
import com.androidrecorder.capture.audio.WavOutput
import com.androidrecorder.capture.audio.WavWriter
import com.androidrecorder.capture.storage.RecordingStore
import com.androidrecorder.capture.storage.RecordingTarget

/**
 * Owns one capture at a time and keeps it alive with a microphone foreground service.
 *
 * Bind to it and call [startCapture] while the app is in the foreground; Android does not allow a
 * microphone foreground service to start from the background. State is published through
 * [CaptureState], which outlives this instance. All methods and state updates run on the main thread.
 */
class CaptureService : Service() {
    inner class LocalBinder : Binder() {
        val service: CaptureService get() = this@CaptureService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val metrics = MetricsPublisher(mainHandler)
    private lateinit var devices: UsbInputDevices
    private lateinit var engine: UsbCaptureEngine
    private lateinit var store: RecordingStore
    private var deviceWatch: AutoCloseable? = null
    private var requestedDeviceId = NO_DEVICE
    private var maxDurationMs: Long? = null
    private var destroyed = false

    private val stopWatchdog = Runnable {
        if (engine.isRunning) markStopTimedOut("watchdog", STOP_TIMEOUT_MS)
    }

    private val timeLimitStop = Runnable { stopCapture(StopCause.TIME_LIMIT) }

    override fun onCreate() {
        super.onCreate()
        val audioManager = getSystemService(AudioManager::class.java)
        devices = UsbInputDevices(audioManager)
        engine = UsbCaptureEngine(audioManager) { event -> mainHandler.post { onCaptureEvent(event) } }
        store = RecordingStore(contentResolver)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            if (CaptureState.status.value.isActive) stopCapture(StopCause.USER) else stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        metrics.stop()
        mainHandler.removeCallbacks(stopWatchdog)
        mainHandler.removeCallbacks(timeLimitStop)
        deviceWatch?.close()
        if (engine.isRunning) {
            engine.stop()
            // The Stopped event still updates CaptureState after this instance is gone.
            if (!engine.join(DESTROY_JOIN_MS)) markStopTimedOut("destroy", DESTROY_JOIN_MS)
        }
        super.onDestroy()
    }

    fun usbInputs(): List<UsbInputDevice> = devices.list()

    /**
     * With [maxDurationMs] the service stops the capture itself, counted from the moment audio starts
     * flowing ([CaptureEvent.Started]), so it ends even if no client is bound.
     */
    fun startCapture(deviceId: Int, config: CaptureConfig, maxDurationMs: Long? = null) {
        require(maxDurationMs == null || maxDurationMs > 0) { "maxDurationMs must be positive, was $maxDurationMs" }
        val current = CaptureState.status.value
        if (current.isActive || engine.isRunning) {
            CaptureLog.line("start_refused", "phase" to current.phase, "engineRunning" to engine.isRunning)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return fail("RECORD_AUDIO permission is not granted")
        }
        val device = devices.find(deviceId) ?: return fail("the selected USB input is no longer attached")

        CaptureState.update { CaptureStatus(phase = CapturePhase.STARTING) }
        if (!enterForeground()) return
        val targets = beginEngine(device, config) ?: return

        // From here the engine owns the writer: failures must go through stopCapture, never close it.
        requestedDeviceId = deviceId
        this.maxDurationMs = maxDurationMs
        val paths = targets.map { it.relativePath }
        CaptureState.update { it.copy(filePaths = paths) }
        paths.forEach { CaptureLog.line("capture_file", "path" to it, "output" to config.output, "maxDurationMs" to maxDurationMs) }
        deviceWatch = runCatching { devices.observe(mainHandler, ::onDevicesChanged) }
            .onFailure { CaptureLog.line("device_watch_failed", "message" to it.message) }
            .getOrNull()
    }

    /** Asks the capture to stop. The file is final only once [CaptureStatus.fileIsFinal] says so. */
    fun stopCapture(cause: StopCause = StopCause.USER) {
        val phase = CaptureState.status.value.phase
        if (phase != CapturePhase.STARTING && phase != CapturePhase.RECORDING) return
        CaptureLog.line("stop_requested", "cause" to cause)
        CaptureState.update { it.copy(phase = CapturePhase.STOPPING, stopCause = cause) }
        mainHandler.removeCallbacks(timeLimitStop)
        engine.stop()
        mainHandler.postDelayed(stopWatchdog, STOP_TIMEOUT_MS)
    }

    /** Creates the session's files and starts the engine. Returns null after cleaning up if anything failed. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun beginEngine(device: AudioDeviceInfo, config: CaptureConfig): List<RecordingTarget>? {
        var targets: List<RecordingTarget> = emptyList()
        var newWriter: WavWriter? = null
        try {
            val files = config.output.files
            targets = store.createSession(config.sampleRate, files.map { it.suffix })
            val outputs = targets.zip(files) { target, file -> WavOutput(target.channel, target.relativePath, file.sourceChannel) }
            val createdWriter = WavWriter(outputs, config.sampleRate, CaptureConfig.CHANNEL_COUNT, config.encoding.fileFormat)
            newWriter = createdWriter
            val newMeter = LevelMeter(CaptureConfig.CHANNEL_COUNT)
            engine.start(device, config, createdWriter, newMeter)
            metrics.start(createdWriter, newMeter)
            return targets
        } catch (e: Exception) {
            // The engine only takes ownership of the writer when start() returns normally.
            runCatching { newWriter?.close() }
            store.delete(targets)
            fail("could not start the capture: ${e.message ?: e.javaClass.simpleName}")
            leaveForeground()
            return null
        }
    }

    private fun onCaptureEvent(event: CaptureEvent) {
        CaptureLog.event(event)
        CaptureState.update { it.reduce(event) }
        if (destroyed) return
        CaptureState.status.value.stopCauseFor(event)?.let(::stopCapture)
        when (event) {
            is CaptureEvent.Started -> maxDurationMs?.let { limit ->
                if (CaptureState.status.value.phase == CapturePhase.RECORDING) mainHandler.postDelayed(timeLimitStop, limit)
            }
            is CaptureEvent.Stopped -> finishCapture()
            else -> Unit
        }
    }

    private fun onDevicesChanged(inputs: List<UsbInputDevice>) {
        if (inputs.none { it.id == requestedDeviceId }) stopCapture(StopCause.DEVICE_DETACHED)
    }

    private fun finishCapture() {
        mainHandler.removeCallbacks(stopWatchdog)
        mainHandler.removeCallbacks(timeLimitStop)
        metrics.stop()
        deviceWatch?.close()
        deviceWatch = null
        requestedDeviceId = NO_DEVICE
        maxDurationMs = null
        leaveForeground()
    }

    private fun markStopTimedOut(at: String, timeoutMs: Long) {
        CaptureLog.line("stop_timeout", "at" to at, "timeoutMs" to timeoutMs)
        CaptureState.update { it.copy(stopTimedOut = true) }
    }

    /** startService keeps the service alive after the activity unbinds; it has no 5-second contract. */
    private fun enterForeground(): Boolean = try {
        startService(Intent(this, CaptureService::class.java))
        startForeground(CaptureNotification.ID, CaptureNotification.build(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        true
    } catch (e: RuntimeException) {
        fail("could not enter the foreground: ${e.message ?: e.javaClass.simpleName}")
        stopSelf()
        false
    }

    private fun leaveForeground() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun fail(message: String) {
        CaptureLog.line("capture_failed", "message" to message)
        CaptureState.update { CaptureStatus(phase = CapturePhase.FAILED, error = message) }
    }

    companion object {
        const val ACTION_STOP = "com.androidrecorder.capture.action.STOP"
        private const val NO_DEVICE = -1
        private const val STOP_TIMEOUT_MS = 3_000L
        private const val DESTROY_JOIN_MS = 1_000L
    }
}
