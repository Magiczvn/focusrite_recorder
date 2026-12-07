package com.androidrecorder.capture.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class TrashedTakeTest {
    private fun wav(id: Long, name: String, expires: Long, video: Boolean = false, size: Long = 100) =
        TrashedFile(id, isMovie = false, displayName = name, sizeBytes = size, expiresSec = expires, videoTake = video)

    private fun mp4(id: Long, name: String, expires: Long, size: Long = 1000) =
        TrashedFile(id, isMovie = true, displayName = name, sizeBytes = size, expiresSec = expires, videoTake = true)

    @Test
    fun originalNameDropsTheTrashedPrefixOnly() {
        assertEquals("261204-202515.mp4", TrashedFile.originalName(".trashed-1798983323-261204-202515.mp4"))
        assertEquals("FixTest.wav", TrashedFile.originalName(".trashed-1798877614-FixTest.wav"))
        // A name that is not a trashed one, or merely contains the pattern, is left alone.
        assertEquals("take.wav", TrashedFile.originalName("take.wav"))
        assertEquals("a.trashed-1-b.wav", TrashedFile.originalName("a.trashed-1-b.wav"))
    }

    @Test
    fun titleDropsPartAndTrackSuffixes() {
        assertEquals("usbcapture-20261203-122223-48000hz", wav(1, ".trashed-9-usbcapture-20261203-122223-48000hz-part02-mic.wav", 9).title)
        assertEquals("261204-202515", mp4(2, ".trashed-9-261204-202515.mp4", 9).title)
    }

    @Test
    fun filesOfOneTakeAreGroupedAndVideoTakesKeepTheirMp4AndWavTogether() {
        val takes = TrashedTake.group(
            listOf(
                wav(1, ".trashed-100-a-part01.wav", 100),
                wav(2, ".trashed-100-a-part01-mic.wav", 100),
                wav(3, ".trashed-100-a-part02.wav", 101),
                mp4(4, ".trashed-200-v.mp4", 200),
                wav(5, ".trashed-200-v.wav", 200, video = true),
            ),
        )
        assertEquals(listOf("video/v", "audio/a"), takes.map { it.key })
        assertEquals(listOf(4L, 5L), takes[0].files.map { it.id }.sorted())
        assertEquals(1100L, takes[0].sizeBytes)
        assertEquals(3, takes[1].files.size)
        assertEquals(100L, takes[1].expiresSec)
    }

    @Test
    fun anAudioAndAVideoTakeWithTheSameTitleStayApart() {
        val takes = TrashedTake.group(listOf(wav(1, ".trashed-5-x.wav", 5), wav(2, ".trashed-5-x.wav", 5, video = true)))
        assertEquals(setOf("audio/x", "video/x"), takes.map { it.key }.toSet())
    }

    @Test
    fun mostRecentlyDeletedComesFirst() {
        val takes = TrashedTake.group(listOf(wav(1, ".trashed-10-old.wav", 10), wav(2, ".trashed-30-new.wav", 30), wav(3, ".trashed-20-mid.wav", 20)))
        assertEquals(listOf("new", "mid", "old"), takes.map { it.title })
    }
}
