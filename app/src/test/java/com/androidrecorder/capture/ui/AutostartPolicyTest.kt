package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.SourceChoice
import com.androidrecorder.capture.audio.UsbInputDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutostartPolicyTest {
    private val scarlett = UsbInputDevice(42, "Scarlett Solo 4th Gen", emptyList(), listOf(2), emptyList())
    private val other = UsbInputDevice(9, "Other interface", emptyList(), listOf(2), emptyList())
    private val request = AutostartRequest.Valid(48_000, SourceChoice.UNPROCESSED, seconds = 10, deviceId = null)
    private val ready = AutostartConditions(
        nowMs = 1_000,
        inputs = listOf(scarlett, other),
        captureActive = false,
        recordGranted = true,
        serviceBound = true,
        inForeground = true,
    )

    private fun decide(conditions: AutostartConditions = ready, req: AutostartRequest.Valid = request, receivedAt: Long = 1_000) =
        AutostartPolicy.decide(req, receivedAt, conditions)

    private fun reasonOf(decision: AutostartDecision): String = when (decision) {
        is AutostartDecision.Wait -> decision.reason
        is AutostartDecision.Drop -> decision.reason
        is AutostartDecision.Start -> error("expected a reason, got $decision")
    }

    @Test
    fun startsOnTheFirstInputWhenNoneIsNamed() {
        assertEquals(AutostartDecision.Start(42), decide())
    }

    @Test
    fun startsOnTheNamedInput() {
        assertEquals(AutostartDecision.Start(9), decide(req = request.copy(deviceId = 9)))
    }

    @Test
    fun waitsForEachUnmetConditionBeforeExpiry() {
        assertTrue(reasonOf(decide(ready.copy(inForeground = false))).contains("foreground"))
        assertTrue(reasonOf(decide(ready.copy(recordGranted = false))).contains("permission"))
        assertTrue(reasonOf(decide(ready.copy(serviceBound = false))).contains("service"))
        assertTrue(reasonOf(decide(ready.copy(inputs = emptyList()))).contains("no USB input"))
        assertTrue(reasonOf(decide(req = request.copy(deviceId = 7))).contains("USB input 7"))
        assertTrue(decide(ready.copy(inputs = emptyList())) is AutostartDecision.Wait)
    }

    @Test
    fun aMissingDeviceThatAppearsBeforeExpiryStillStarts() {
        val waiting = decide(ready.copy(inputs = emptyList(), nowMs = 5_000))
        val attached = decide(ready.copy(nowMs = 9_000))

        assertTrue(waiting is AutostartDecision.Wait)
        assertEquals(AutostartDecision.Start(42), attached)
    }

    @Test
    fun dropsOnceExpiredWithTheReasonItWasWaitingFor() {
        val expired = decide(ready.copy(recordGranted = false, nowMs = 1_000 + AutostartPolicy.EXPIRY_MS))

        assertTrue(expired is AutostartDecision.Drop)
        assertTrue(reasonOf(expired).startsWith("expired"))
        assertTrue(reasonOf(expired).contains("permission"))
    }

    @Test
    fun conditionsMetAfterExpiryStillStartBecauseThereWasNothingToWaitFor() {
        assertEquals(AutostartDecision.Start(42), decide(ready.copy(nowMs = 1_000 + AutostartPolicy.EXPIRY_MS * 2)))
    }

    @Test
    fun anActiveCaptureDropsTheRequestImmediately() {
        val decision = decide(ready.copy(captureActive = true))

        assertTrue(decision is AutostartDecision.Drop)
        assertTrue(reasonOf(decision).contains("already active"))
    }
}
