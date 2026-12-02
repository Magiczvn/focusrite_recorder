package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.UsbInputDevice

sealed interface AutostartDecision {
    data class Wait(val reason: String) : AutostartDecision

    data class Drop(val reason: String) : AutostartDecision

    data class Start(val deviceId: Int) : AutostartDecision
}

/** Conditions an autostart request waits for, observed at one moment. */
data class AutostartConditions(
    val nowMs: Long,
    val inputs: List<UsbInputDevice>,
    val captureActive: Boolean,
    val recordGranted: Boolean,
    val serviceBound: Boolean,
    val inForeground: Boolean,
)

/**
 * Decides what to do with a pending autostart. A request waits for its conditions for at most
 * [EXPIRY_MS], so a capture never starts long after the adb command that asked for it.
 */
object AutostartPolicy {
    const val EXPIRY_MS = 10_000L

    fun decide(request: AutostartRequest.Valid, receivedAtMs: Long, now: AutostartConditions): AutostartDecision {
        if (now.captureActive) return AutostartDecision.Drop("a capture is already active")
        val device = if (request.deviceId != null) {
            now.inputs.firstOrNull { it.id == request.deviceId }
        } else {
            now.inputs.firstOrNull()
        }
        val unmet = when {
            !now.inForeground -> "the app is not in the foreground (unlock the phone and keep the screen on)"
            !now.recordGranted -> "the microphone permission is not granted"
            !now.serviceBound -> "the capture service is not connected yet"
            device == null -> if (request.deviceId != null) "USB input ${request.deviceId} is not attached" else "no USB input is attached"
            else -> null
        }
        return when {
            unmet == null -> AutostartDecision.Start(device!!.id)
            now.nowMs - receivedAtMs >= EXPIRY_MS -> AutostartDecision.Drop("expired after ${EXPIRY_MS / 1_000} s: $unmet")
            else -> AutostartDecision.Wait(unmet)
        }
    }
}
