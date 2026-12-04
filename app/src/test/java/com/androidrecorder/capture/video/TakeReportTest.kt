package com.androidrecorder.capture.video

import com.androidrecorder.capture.storage.TakeFolder
import com.androidrecorder.capture.video.VideoTake.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeReportTest {
    // Environment.DIRECTORY_* are null in JVM tests, so the expected text uses the same constant.
    private val wavDir = TakeFolder.VIDEO.relativeDir
    private val clean = VideoTake(Phase.ENDED, "t", audioSaved = true, videoSaved = true)

    @Test
    fun aFailedMuxKeepsTheWavAndSaysWhy() {
        val (text, isError) = takeReport(clean, TakeFinisher.Result.Failed("disk full"))
        assertTrue(isError)
        assertEquals("The video could not be saved (disk full). Saved WAV in $wavDir.", text)
    }

    @Test
    fun aTakeWithoutVideoOrSoundReportsTheProblemOnly() {
        val take = VideoTake(Phase.ENDED, "t", audioSaved = false, videoSaved = false, problem = "the camera could not start recording")
        val (text, isError) = takeReport(take, null)
        assertTrue(isError)
        assertEquals("Video take failed: the camera could not start recording.", text)
    }

    @Test
    fun aStoppedTakeNamesTheReasonAndTheWavStillSaved() {
        val take = clean.copy(problem = "the app left the screen")
        val (text, isError) = takeReport(take, null)
        assertTrue(isError)
        assertEquals("Video take stopped: the app left the screen. Saved WAV in $wavDir.", text)
    }

    @Test
    fun aCleanTakeWithNothingPublishedIsNotReportedAsClean() {
        val (_, isError) = takeReport(clean, TakeFinisher.Result.Failed("x"))
        assertTrue(isError)
        assertFalse(takeReport(clean.copy(audioSaved = false, problem = "p"), null).first.startsWith("Saved t"))
    }
}
