package com.androidrecorder.capture.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateSourcesTest {
    @Test
    fun autoTriesUnprocessedThenVoiceRecognitionOnly() {
        assertEquals(listOf(SourceChoice.UNPROCESSED, SourceChoice.VOICE_RECOGNITION), CaptureRecordFactory.candidateSources(SourceChoice.AUTO))
    }

    @Test
    fun anExplicitSourceHasNoFallback() {
        for (choice in listOf(SourceChoice.UNPROCESSED, SourceChoice.VOICE_RECOGNITION, SourceChoice.MIC)) {
            assertEquals(listOf(choice), CaptureRecordFactory.candidateSources(choice))
        }
    }
}
