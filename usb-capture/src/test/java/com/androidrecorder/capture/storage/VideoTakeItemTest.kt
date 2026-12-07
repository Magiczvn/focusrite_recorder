package com.androidrecorder.capture.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoTakeItemTest {
    private fun video(title: String, added: Long) = VideoFile(added, "$title.mp4", 100, 5_000, added)
    private fun sound(title: String, added: Long) = RecordingSession(title, listOf(RecordingFile(added, "$title.wav", 10, added, info = null)))

    @Test
    fun pairsByTitleNewestFirst() {
        val takes = VideoTakeItem.join(
            listOf(video("a", 10), video("b", 30)),
            listOf(sound("a", 9), sound("b", 29)),
        )
        assertEquals(listOf("b", "a"), takes.map { it.title })
        assertEquals("a", takes[1].sound?.title)
        assertEquals(110, takes[1].sizeBytes)
    }

    @Test
    fun aTakeWithOnlyOneSideIsStillListed() {
        val takes = VideoTakeItem.join(listOf(video("v", 5)), listOf(sound("s", 7)))
        assertEquals(listOf("s", "v"), takes.map { it.title })
        assertNull(takes[0].video)
        assertNull(takes[1].sound)
    }

    @Test
    fun theTitleDropsOnlyTheExtension() {
        assertEquals("261204-062139", VideoFile(1, "261204-062139.mp4", 0, 0, 0).title)
    }
}
