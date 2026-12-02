package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.UsbInputDevice
import com.androidrecorder.capture.service.CapturePhase
import com.androidrecorder.capture.service.CaptureStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsUiStateTest {
    private val scarlett = UsbInputDevice(42, "Scarlett Solo 4th Gen", listOf(44_100, 48_000, 96_000), listOf(2), emptyList())
    private val ready = DiagnosticsUiState(
        permissions = PermissionState(recordAudio = true, notifications = true),
        serviceBound = true,
        devices = listOf(scarlett),
        selectedDeviceId = 42,
    )

    @Test
    fun startNeedsPermissionServiceAndDevice() {
        assertTrue(ready.canStart)
        assertFalse(ready.copy(permissions = PermissionState(recordAudio = false, notifications = true)).canStart)
        assertFalse(ready.copy(serviceBound = false).canStart)
        assertFalse(ready.copy(devices = emptyList()).canStart)
        assertFalse(ready.copy(selectedDeviceId = 7).canStart)
    }

    @Test
    fun missingNotificationPermissionDoesNotBlockRecording() {
        assertTrue(ready.copy(permissions = PermissionState(recordAudio = true, notifications = false)).canStart)
    }

    @Test
    fun activeCaptureBlocksStartAndSelectionChanges() {
        CapturePhase.entries.forEach { phase ->
            val state = ready.copy(status = CaptureStatus(phase = phase))
            val active = phase == CapturePhase.STARTING || phase == CapturePhase.RECORDING || phase == CapturePhase.STOPPING
            assertTrue("$phase", state.canStart == !active)
            assertTrue("$phase", state.canEditSelection == !active)
        }
    }

    @Test
    fun stopIsOfferedOnlyWhileStartingOrRecording() {
        assertTrue(ready.copy(status = CaptureStatus(phase = CapturePhase.STARTING)).canStop)
        assertTrue(ready.copy(status = CaptureStatus(phase = CapturePhase.RECORDING)).canStop)
        assertFalse(ready.copy(status = CaptureStatus(phase = CapturePhase.STOPPING)).canStop)
        assertFalse(ready.canStop)
    }

    @Test
    fun selectionFallsBackToTheFirstInputWhenTheChosenOneIsGone() {
        val other = scarlett.copy(id = 9, name = "Other")
        assertEquals(9, DiagnosticsUiState.resolveDeviceId(listOf(scarlett, other), 9))
        assertEquals(42, DiagnosticsUiState.resolveDeviceId(listOf(scarlett, other), 7))
        assertEquals(42, DiagnosticsUiState.resolveDeviceId(listOf(scarlett, other), null))
        assertNull(DiagnosticsUiState.resolveDeviceId(emptyList(), 42))
    }

    @Test
    fun ratesAreFlaggedOnlyWhenTheDeviceDeclaresItsRates() {
        assertTrue(ready.rateNotAdvertised(192_000))
        assertFalse(ready.rateNotAdvertised(48_000))
        val undeclared = ready.copy(devices = listOf(scarlett.copy(sampleRates = emptyList())))
        assertFalse(undeclared.rateNotAdvertised(192_000))
    }
}
