package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.SourceChoice
import com.androidrecorder.capture.audio.UsbInputDevice
import com.androidrecorder.capture.service.CaptureMetrics
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureStatus

/** [recordAudioBlocked]: denied with "don't ask again"; only the system settings screen can grant it now. */
data class PermissionState(
    val recordAudio: Boolean = false,
    val notifications: Boolean = false,
    val recordAudioBlocked: Boolean = false,
)

/** Everything the diagnostics screen draws. Selections are what the tester asks for, not what the device delivers. */
data class DiagnosticsUiState(
    val permissions: PermissionState = PermissionState(),
    val serviceBound: Boolean = false,
    val devices: List<UsbInputDevice> = emptyList(),
    val selectedDeviceId: Int? = null,
    val sampleRate: Int = DEFAULT_RATE,
    val source: SourceChoice = SourceChoice.AUTO,
    val status: CaptureStatus = CaptureStatus(),
    val metrics: CaptureMetrics = CaptureMetrics(),
    val autostartNote: String? = null,
) {
    val selectedDevice: UsbInputDevice? get() = devices.firstOrNull { it.id == selectedDeviceId }

    val canEditSelection: Boolean get() = !status.isActive

    val canStart: Boolean
        get() = permissions.recordAudio && serviceBound && selectedDevice != null && !status.isActive

    val canStop: Boolean
        get() = status.phase == CapturePhase.STARTING || status.phase == CapturePhase.RECORDING

    /** The device lists its rates and does not list this one. An empty list means "not declared". */
    fun rateNotAdvertised(rate: Int): Boolean {
        val rates = selectedDevice?.sampleRates ?: return false
        return rates.isNotEmpty() && rate !in rates
    }

    companion object {
        const val DEFAULT_RATE = 48_000

        /** The chosen input if it is still attached, otherwise the first one. */
        fun resolveDeviceId(inputs: List<UsbInputDevice>, chosenId: Int?): Int? =
            (inputs.firstOrNull { it.id == chosenId } ?: inputs.firstOrNull())?.id

        val RATES = CaptureConfig.SUPPORTED_RATES
        val SOURCES = SourceChoice.entries.toList()
    }
}
