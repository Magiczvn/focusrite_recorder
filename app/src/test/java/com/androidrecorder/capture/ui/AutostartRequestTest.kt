package com.androidrecorder.capture.ui

import com.androidrecorder.capture.audio.CaptureEncoding
import com.androidrecorder.capture.audio.ChannelLayout
import com.androidrecorder.capture.audio.OutputMode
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
        encoding: String? = null,
        layout: String? = null,
        output: String? = null,
        partMinutes: Int? = null,
    ) = AutostartRequest.parse(isDebugBuild, autostart, rate, source, seconds, deviceId, encoding, layout, output, partMinutes)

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

    @Test
    fun encodingDefaultsToPcm16AndAcceptsTheOthers() {
        assertEquals(CaptureEncoding.PCM_16, (parse() as AutostartRequest.Valid).encoding)
        assertEquals(CaptureEncoding.FLOAT, (parse(encoding = "float") as AutostartRequest.Valid).encoding)
        assertEquals(CaptureEncoding.PCM_32, (parse(encoding = "pcm_32") as AutostartRequest.Valid).encoding)
        assertEquals(CaptureEncoding.PCM_24_PACKED, (parse(encoding = " PCM_24_Packed ") as AutostartRequest.Valid).encoding)
        assertRejected(parse(encoding = "pcm_8"), "encoding")
    }

    @Test
    fun layoutDefaultsToStereoAndAcceptsIndex() {
        assertEquals(ChannelLayout.STEREO, (parse() as AutostartRequest.Valid).layout)
        assertEquals(ChannelLayout.INDEX, (parse(layout = "Index") as AutostartRequest.Valid).layout)
        assertRejected(parse(layout = "mono"), "layout")
    }

    @Test
    fun outputDefaultsToStereoAndAcceptsSplitAndBoth() {
        assertEquals(OutputMode.STEREO, (parse() as AutostartRequest.Valid).output)
        assertEquals(OutputMode.SPLIT, (parse(output = "split") as AutostartRequest.Valid).output)
        assertEquals(OutputMode.BOTH, (parse(output = " Both ") as AutostartRequest.Valid).output)
        assertRejected(parse(output = "mono"), "output")
    }

    @Test
    fun partMinutesIsOptionalAndBounded() {
        assertEquals(null, (parse() as AutostartRequest.Valid).partMinutes)
        assertEquals(1, (parse(partMinutes = 1) as AutostartRequest.Valid).partMinutes)
        assertRejected(parse(partMinutes = 0), "partMinutes")
        assertRejected(parse(partMinutes = 24 * 60 + 1), "partMinutes")
    }
}
