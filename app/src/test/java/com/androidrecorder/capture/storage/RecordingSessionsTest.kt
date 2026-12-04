package com.androidrecorder.capture.storage

import com.androidrecorder.capture.audio.WavInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingSessionsTest {
    private var nextId = 1L

    private fun info(seconds: Int, complete: Boolean = true) = WavInfo(
        formatTag = 1, channels = 2, sampleRate = 48_000, bitsPerSample = 16, dataOffset = 44,
        declaredDataBytes = if (complete) seconds * 192_000L else 0, availableDataBytes = seconds * 192_000L,
    )

    private fun file(name: String, date: Long = 100, seconds: Int = 60, complete: Boolean = true) =
        RecordingFile(nextId++, name, seconds * 192_000L + 44, date, info(seconds, complete))

    @Test
    fun namesSplitIntoSessionPartAndTrack() {
        assertEquals(RecordingName("usbcapture-20261203-122223-48000hz", 2, "mic"), RecordingName.parse("usbcapture-20261203-122223-48000hz-part02-mic.wav"))
        assertEquals(RecordingName("usbcapture-20261203-122223-48000hz", null, "inst"), RecordingName.parse("usbcapture-20261203-122223-48000hz-inst.wav"))
        assertEquals(RecordingName("261203-122223", 3, null), RecordingName.parse("261203-122223-part03.wav"))
        assertEquals(RecordingName("261203-122223", null, "mic"), RecordingName.parse("261203-122223-mic.wav"))
        assertEquals(RecordingName("Live at home", null, null), RecordingName.parse("Live at home.wav"))
        assertEquals(RecordingName("odd name", null, null), RecordingName.parse("odd name.mp3"))
    }

    @Test
    fun renamingKeepsPartAndTrack() {
        assertEquals("Gig-part03-inst.wav", RecordingName.parse("usbcapture-20261203-122223-48000hz-part03-inst.wav").withSession("Gig"))
        assertEquals("Gig.wav", RecordingName.parse("usbcapture-20261203-122223-48000hz.wav").withSession("Gig"))
    }

    @Test
    fun filesGroupIntoSessionsNewestFirstWithTracksAndPartsInOrder() {
        val sessions = RecordingSession.group(
            listOf(
                file("a-part02-inst.wav", date = 200),
                file("b.wav", date = 300, seconds = 5),
                file("a-part01-mic.wav", date = 100),
                file("a-part01-inst.wav", date = 100),
                file("a-part02-mic.wav", date = 200, seconds = 30),
            ),
        )
        assertEquals(listOf("b", "a"), sessions.map { it.title })
        val a = sessions[1]
        assertEquals(listOf("inst", "mic"), a.tracks.keys.toList())
        assertEquals(listOf("a-part01-mic.wav", "a-part02-mic.wav"), a.tracks["mic"]!!.map { it.displayName })
        assertEquals(120_000L, a.durationMs)
        assertEquals("48 kHz 16-bit PCM", a.formatLabel)
        assertFalse(a.isIncomplete)
    }

    @Test
    fun oneIncompleteFileMarksTheSession() {
        val session = RecordingSession.group(listOf(file("s.wav"), file("s-mic.wav", complete = false))).single()
        assertTrue(session.isIncomplete)
        assertEquals(listOf(null, "mic"), session.tracks.keys.toList())
    }

    @Test
    fun titlesAreSanitisedForFileNames() {
        assertEquals("Gig _ 3_4", RecordingRepository.sanitizeTitle("  Gig / 3:4 "))
        assertEquals("trailing", RecordingRepository.sanitizeTitle("trailing..."))
        assertEquals("", RecordingRepository.sanitizeTitle("   "))
    }
}
