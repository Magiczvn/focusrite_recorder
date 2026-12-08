package com.androidrecorder.capture.service

import android.Manifest
import android.annotation.SuppressLint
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
import com.androidrecorder.capture.audio.BuiltInMic
import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.CaptureEvent
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.LevelMeter
import com.androidrecorder.capture.audio.UsbCaptureEngine
import com.androidrecorder.capture.audio.UsbInputDevice
import com.androidrecorder.capture.audio.UsbInputDevices
import com.androidrecorder.capture.audio.describe
import com.androidrecorder.capture.storage.RecordingStore
import com.androidrecorder.capture.storage.RecordingTarget
import com.androidrecorder.capture.storage.TakeName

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
    private lateinit var audioManager: AudioManager
    private lateinit var devices: UsbInputDevices
    private lateinit var engine: UsbCaptureEngine
    private lateinit var store: RecordingStore
    private var deviceWatch: AutoCloseable? = null
    private var requestedDeviceId = NO_DEVICE
    private var maxDurationMs: Long? = null
    private var destroyed = false

    private val stopWatchdog = Runnable {
        if (!engine.isRunning) return@Runnable
        markStopTimedOut("watchdog", STOP_TIMEOUT_MS)
        // A read that never returns keeps the thread from seeing the stop flag; stopping the record frees it.
        CaptureLog.line("stop_abort", "at" to "watchdog", "aborted" to engine.abort())
    }

    private val timeLimitStop = Runnable { stopCapture(StopCause.TIME_LIMIT) }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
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
     * flowing ([CaptureEvent.Started]), so it ends even if no client is bound. [take] names the files
     * and picks their folder; [CaptureStatus.take] carries it so a caller can tell its own take.
     */
    fun startCapture(deviceId: Int, config: CaptureConfig, maxDurationMs: Long? = null, take: TakeName = TakeName.audio()) {
        if (!canStart(maxDurationMs)) return
        val device = devices.find(deviceId) ?: return fail("the selected USB input is no longer attached")
        begin(device, deviceId, config, maxDurationMs, take)
    }

    /**
     * Same as [startCapture] on the phone's own microphone, for a caller that asked for it explicitly.
     * Attaching or detaching other devices does not stop it; a reroute to another input does.
     */
    fun startBuiltInMicCapture(config: CaptureConfig, maxDurationMs: Long? = null, take: TakeName = TakeName.audio()) {
        if (!canStart(maxDurationMs)) return
        val device = BuiltInMic.find(audioManager) ?: return fail("this phone reports no built-in microphone")
        begin(device, watchedDeviceId = null, config, maxDurationMs, take)
    }

    private fun canStart(maxDurationMs: Long?): Boolean {
        require(maxDurationMs == null || maxDurationMs > 0) { "maxDurationMs must be positive, was $maxDurationMs" }
        val current = CaptureState.status.value
        if (current.isActive || engine.isRunning) {
            CaptureLog.line("start_refused", "phase" to current.phase, "engineRunning" to engine.isRunning)
            return false
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            fail("RECORD_AUDIO permission is not granted")
            return false
        }
        return true
    }

    /** [watchedDeviceId] is the USB input whose detach stops the take; null watches nothing. */
    @SuppressLint("MissingPermission") // checked in canStart
    private fun begin(device: AudioDeviceInfo, watchedDeviceId: Int?, config: CaptureConfig, maxDurationMs: Long?, take: TakeName) {
        CaptureState.update { CaptureStatus(phase = CapturePhase.STARTING, take = take) }
        if (!enterForeground()) return
        val targets = beginEngine(device, config, take) ?: return

        // From here the engine owns the writer: failures must go through stopCapture, never close it.
        requestedDeviceId = watchedDeviceId ?: NO_DEVICE
        this.maxDurationMs = maxDurationMs
        CaptureLog.line("capture_session", "take" to take.session, "folder" to take.folder, "device" to device.describe(), "output" to config.output, "partMinutes" to config.partMinutes, "maxDurationMs" to maxDurationMs)
        onPartOpened(1, targets)
        if (watchedDeviceId == null) return
        deviceWatch = runCatching { devices.observe(mainHandler, ::onDevicesChanged) }
            .onFailure { CaptureLog.line("device_watch_failed", "message" to it.message) }
            .getOrNull()
    }

    /**
     * Asks the capture to stop. The file is final only once [CaptureStatus.fileIsFinal] says so. Returns
     * true if this call requested the stop. A repeated stop after the watchdog fired forces the record to stop.
     */
    fun stopCapture(cause: StopCause = StopCause.USER): Boolean {
        val status = CaptureState.status.value
        if (status.phase == CapturePhase.STOPPING && status.stopTimedOut) {
            CaptureLog.line("stop_abort", "at" to "repeat", "aborted" to engine.abort())
            return false
        }
        if (status.phase != CapturePhase.STARTING && status.phase != CapturePhase.RECORDING) return false
        CaptureLog.line("stop_requested", "cause" to cause)
        CaptureState.update { it.copy(phase = CapturePhase.STOPPING, stopCause = cause) }
        mainHandler.removeCallbacks(timeLimitStop)
        engine.stop()
        mainHandler.postDelayed(stopWatchdog, STOP_TIMEOUT_MS)
        return true
    }

    /** Creates the session's files and starts the engine. Returns null after cleaning up if anything failed. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun beginEngine(device: AudioDeviceInfo, config: CaptureConfig, take: TakeName): List<RecordingTarget>? {
        var session: CaptureSessionFiles? = null
        try {
            val opened = store.openSession(config, take) { part, targets ->
                mainHandler.post { onPartOpened(part, targets) }
            }
            session = opened
            val newMeter = LevelMeter(CaptureConfig.CHANNEL_COUNT)
            engine.start(device, config, opened.writer, newMeter)
            metrics.start(opened.writer, newMeter)
            return opened.firstPart
        } catch (e: Exception) {
            // The engine only takes ownership of the writer when start() returns normally.
            session?.let {
                runCatching { it.writer.close() }
                store.delete(it.firstPart)
            }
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

    private fun onPartOpened(part: Int, targets: List<RecordingTarget>) {
        val paths = targets.map { it.relativePath }
        CaptureState.update { it.copy(filePaths = it.filePaths + paths) }
        paths.forEach { CaptureLog.line("capture_file", "part" to part, "path" to it) }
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
