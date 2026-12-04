package com.androidrecorder.capture.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingNameRulesTest {
    @Test
    fun plainNamesAreAccepted() {
        assertNull(RecordingName.titleProblem("Live at home"))
        assertNull(RecordingName.titleProblem("261203-122223"))
        assertNull(RecordingName.titleProblem("guitar-micro"))
        assertNull(RecordingName.titleProblem("Bản thu số 1"))
    }

    @Test
    fun namesThatWouldReadAsTrackOrPartAreRefused() {
        assertNotNull(RecordingName.titleProblem("vocal-mic"))
        assertNotNull(RecordingName.titleProblem("Lead-MIC"))
        assertNotNull(RecordingName.titleProblem("bass-inst"))
        assertNotNull(RecordingName.titleProblem("song-part02"))
        assertNotNull(RecordingName.titleProblem("song-part02-mic"))
    }

    @Test
    fun emptyAndDotNamesAreRefused() {
        assertEquals("Enter a name.", RecordingName.titleProblem(""))
        assertEquals("A name cannot start with a dot.", RecordingName.titleProblem(".hidden"))
    }

    @Test
    fun sanitizeReplacesUnsafeCharactersAndCapsLength() {
        assertEquals("a_b_c", RecordingRepository.sanitizeTitle(" a/b:c "))
        assertEquals("take", RecordingRepository.sanitizeTitle("take. "))
        assertEquals(100, RecordingRepository.sanitizeTitle("x".repeat(150)).length)
    }

    @Test
    fun nameProblemChecksTheSanitisedName() {
        assertEquals("Enter a name.", RecordingRepository.nameProblem("   "))
        assertNotNull(RecordingRepository.nameProblem(" vocal-mic "))
        assertNull(RecordingRepository.nameProblem("vocal"))
    }

    @Test
    fun clashIgnoresCaseTrackAndPartSuffixes() {
        val others = listOf("guitar.wav", "Song-part01-inst.wav", "Song-part01-mic.wav")
        assertEquals("guitar", RecordingRepository.clashingTitle(others, "Guitar"))
        assertEquals("Song", RecordingRepository.clashingTitle(others, "song"))
        assertNull(RecordingRepository.clashingTitle(others, "guitar 2"))
        assertNull(RecordingRepository.clashingTitle(emptyList(), "guitar"))
    }
}
