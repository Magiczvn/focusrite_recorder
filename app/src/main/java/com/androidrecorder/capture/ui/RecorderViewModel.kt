package com.androidrecorder.capture.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.OutputMode
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureState
import com.androidrecorder.capture.service.StopCause
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One-tap recording with the saved [RecorderSettings] from the first attached USB input. Main thread only. */
class RecorderViewModel(application: Application) : AndroidViewModel(application) {
    private val connection = CaptureConnection(application)
    private val settingsStore = RecorderSettingsStore(application)
    private val settings = MutableStateFlow(settingsStore.load())
    private val permissions = MutableStateFlow(PermissionState())
    private val meterState = MutableStateFlow(MeterState())

    val meters: StateFlow<MeterState> = meterState.asStateFlow()

    val uiState: StateFlow<RecorderUiState> = combine(
        combine(permissions, settings, ::Pair),
        connection.service.map { it != null },
        connection.devices,
        CaptureState.status,
        CaptureState.metrics,
    ) { (granted, chosen), bound, inputs, status, metrics ->
        RecorderUiState(
            permissions = granted,
            serviceBound = bound,
            input = inputs.firstOrNull(),
            settings = chosen,
            status = status,
            framesWritten = metrics.framesWritten,
            droppedBlocks = metrics.droppedBlocks,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecorderUiState())

    init {
        viewModelScope.launch {
            CaptureState.metrics.collect { metrics ->
                if (CaptureState.status.value.phase == CapturePhase.RECORDING) {
                    meterState.update { it.update(metrics, SystemClock.elapsedRealtime()) }
                }
            }
        }
        viewModelScope.launch {
            CaptureState.status.collect { status -> if (!status.isActive) meterState.update { it.idle() } }
        }
    }

    override fun onCleared() {
        connection.close()
    }

    fun setPermissions(state: PermissionState) {
        permissions.value = state
    }

    fun record() {
        val state = uiState.value
        val input = state.input ?: return
        if (!state.canRecord) return
        meterState.value = MeterState()
        val config = state.settings.toCaptureConfig()
        CaptureLog.line("recorder_start", "deviceId" to input.id, "output" to config.output, "partMinutes" to config.partMinutes)
        connection.service.value?.startCapture(input.id, config)
    }

    fun stop() {
        connection.service.value?.stopCapture(StopCause.USER)
    }

    fun clearClip(channel: Int) = meterState.update { it.clearClip(channel) }

    fun selectOutput(output: OutputMode) = changeSettings { it.copy(output = output) }

    fun selectPartMinutes(minutes: Int?) = changeSettings { it.copy(partMinutes = minutes) }

    private fun changeSettings(change: (RecorderSettings) -> RecorderSettings) {
        if (!uiState.value.canChangeSettings) return
        settings.update(change)
        settingsStore.save(settings.value)
    }
}
