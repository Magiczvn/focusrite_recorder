package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.SourceChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutostartRequestTest {
    private fun parse(
        isDebugBuild: Boolean = true,
        autostart: Boolean = true,
        rate: Int? = 48_000,
        source: String? = "unprocessed",
        seconds: Int? = 10,
        deviceId: Int? = null,
    ) = AutostartRequest.parse(isDebugBuild, autostart, rate, source, seconds, deviceId)

    private fun assertRejected(request: AutostartRequest, mention: String) {
        assertTrue("expected Rejected, was $request", request is AutostartRequest.Rejected)
        assertTrue((request as AutostartRequest.Rejected).reason.contains(mention))
    }

    @Test
    fun releaseBuildIgnoresEvenAValidRequest() {
        assertEquals(AutostartRequest.None, parse(isDebugBuild = false))
    }

    @Test
    fun launchWithoutTheAutostartFlagIsNotARequest() {
        assertEquals(AutostartRequest.None, parse(autostart = false))
    }

    @Test
    fun validRequestCarriesEveryValue() {
        assertEquals(
            AutostartRequest.Valid(96_000, SourceChoice.VOICE_RECOGNITION, 30, deviceId = 42),
            parse(rate = 96_000, source = " Voice_Recognition ", seconds = 30, deviceId = 42),
        )
    }

    @Test
    fun missingSourceMeansAuto() {
        assertEquals(SourceChoice.AUTO, (parse(source = null) as AutostartRequest.Valid).source)
    }

    @Test
    fun rateMustBeOneOfTheSupportedRates() {
        assertRejected(parse(rate = null), "rate")
        assertRejected(parse(rate = 0), "rate")
        assertRejected(parse(rate = 22_050), "rate")
    }

    @Test
    fun secondsMustBePresentAndBounded() {
        assertRejected(parse(seconds = null), "seconds")
        assertRejected(parse(seconds = 0), "seconds")
        assertRejected(parse(seconds = AutostartRequest.MAX_SECONDS + 1), "seconds")
        assertEquals(AutostartRequest.MAX_SECONDS, (parse(seconds = AutostartRequest.MAX_SECONDS) as AutostartRequest.Valid).seconds)
    }

    @Test
    fun unknownSourceIsRejected() {
        assertRejected(parse(source = "camcorder"), "source")
    }
}
