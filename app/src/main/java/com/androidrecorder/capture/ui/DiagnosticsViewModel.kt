package com.androidrecorder.capture.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.SourceChoice
import com.androidrecorder.capture.audio.UsbInputDevices
import com.androidrecorder.capture.service.CaptureService
import com.androidrecorder.capture.service.CaptureState
import com.androidrecorder.capture.service.StopCause
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Binds to [CaptureService] for commands; status and metrics come from [CaptureState], which
 * outlives both this ViewModel and the service instance. All methods run on the main thread.
 */
class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    private data class Selection(val deviceId: Int?, val sampleRate: Int, val source: SourceChoice, val autostartNote: String?)
    private class Pending(val request: AutostartRequest.Valid, val receivedAtMs: Long)

    private val devices = UsbInputDevices(application.getSystemService(AudioManager::class.java))
    private val selection = MutableStateFlow(Selection(null, DiagnosticsUiState.DEFAULT_RATE, SourceChoice.AUTO, null))
    private val deviceList = MutableStateFlow(devices.list())
    private val permissions = MutableStateFlow(PermissionState())
    private val service = MutableStateFlow<CaptureService?>(null)
    private var inForeground = false
    private var pending: Pending? = null
    private var expiryCheck: Job? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service.value = (binder as? CaptureService.LocalBinder)?.service
            tryAutostart()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service.value = null
        }
    }

    private val deviceWatch = devices.observe(Handler(Looper.getMainLooper())) {
        deviceList.value = it
        tryAutostart()
    }

    val uiState: StateFlow<DiagnosticsUiState> = combine(
        combine(selection, deviceList, ::Pair),
        permissions,
        service.map { it != null },
        CaptureState.status,
        CaptureState.metrics,
    ) { (chosen, inputs), granted, bound, status, metrics ->
        DiagnosticsUiState(
            permissions = granted,
            serviceBound = bound,
            devices = inputs,
            selectedDeviceId = DiagnosticsUiState.resolveDeviceId(inputs, chosen.deviceId),
            sampleRate = chosen.sampleRate,
            source = chosen.source,
            status = status,
            metrics = metrics,
            autostartNote = chosen.autostartNote,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DiagnosticsUiState())

    init {
        val app = getApplication<Application>()
        if (!app.bindService(Intent(app, CaptureService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            CaptureLog.line("service_bind_failed")
        }
    }

    override fun onCleared() {
        deviceWatch.close()
        getApplication<Application>().unbindService(connection)
    }

    fun setPermissions(state: PermissionState) {
        permissions.value = state
        tryAutostart()
    }

    /** Called from the activity's onStart/onStop: a microphone service may only start in the foreground. */
    fun setInForeground(visible: Boolean) {
        inForeground = visible
        tryAutostart()
    }

    fun selectDevice(id: Int) = selection.update { it.copy(deviceId = id) }

    fun selectRate(rate: Int) = selection.update { it.copy(sampleRate = rate) }

    fun selectSource(source: SourceChoice) = selection.update { it.copy(source = source) }

    fun start() {
        val state = uiState.value
        val deviceId = state.selectedDeviceId ?: return
        if (!state.canStart) return
        service.value?.startCapture(deviceId, CaptureConfig(state.sampleRate, state.source))
    }

    fun stop() {
        service.value?.stopCapture(StopCause.USER)
    }

    /** A newer request replaces one that has not started yet. */
    fun autostart(request: AutostartRequest.Valid) {
        CaptureLog.line(
            "autostart_received",
            "rate" to request.sampleRate,
            "source" to request.source,
            "encoding" to request.encoding,
            "layout" to request.layout,
            "output" to request.output,
            "partMinutes" to request.partMinutes,
            "seconds" to request.seconds,
            "deviceId" to request.deviceId,
        )
        pending = Pending(request, SystemClock.elapsedRealtime())
        expiryCheck?.cancel()
        expiryCheck = viewModelScope.launch {
            delay(AutostartPolicy.EXPIRY_MS)
            tryAutostart()
        }
        tryAutostart()
    }

    fun reportAutostartRejected(reason: String) {
        CaptureLog.line("autostart_rejected", "reason" to reason)
        selection.update { it.copy(autostartNote = "Autostart rejected: $reason") }
    }

    private fun tryAutostart() {
        val current = pending ?: return
        val conditions = AutostartConditions(
            nowMs = SystemClock.elapsedRealtime(),
            inputs = deviceList.value,
            captureActive = CaptureState.status.value.isActive,
            recordGranted = permissions.value.recordAudio,
            serviceBound = service.value != null,
            inForeground = inForeground,
        )
        when (val decision = AutostartPolicy.decide(current.request, current.receivedAtMs, conditions)) {
            is AutostartDecision.Wait -> selection.update { it.copy(autostartNote = "Autostart waiting: ${decision.reason}") }
            is AutostartDecision.Drop -> {
                clearPending()
                reportAutostartRejected(decision.reason)
            }
            is AutostartDecision.Start -> {
                clearPending()
                val request = current.request
                selection.value = Selection(decision.deviceId, request.sampleRate, request.source, "Autostart: ${request.seconds} s capture")
                service.value?.startCapture(decision.deviceId, CaptureConfig(request.sampleRate, request.source, request.encoding, request.layout, request.output, request.partMinutes), request.seconds * 1_000L)
            }
        }
    }

    private fun clearPending() {
        pending = null
        expiryCheck?.cancel()
        expiryCheck = null
    }
}
