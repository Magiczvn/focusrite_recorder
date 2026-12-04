package com.androidrecorder.capture.video

import com.androidrecorder.capture.video.VideoTake.Effect
import com.androidrecorder.capture.video.VideoTake.Event
import com.androidrecorder.capture.video.VideoTake.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTakeTest {
    private fun VideoTake.run(vararg events: Event): Pair<VideoTake, List<Effect>> {
        var take = this
        val effects = mutableListOf<Effect>()
        for (event in events) {
            val step = take.reduce(event)
            take = step.take
            effects += step.effects
        }
        return take to effects
    }

    private val recording = VideoTake().run(Event.Record("t"), Event.AudioRecording, Event.VideoStarted).first

    @Test
    fun audioStartsFirstAndVideoOnlyOnceAudioRecordsFromUsb() {
        val (starting, first) = VideoTake().run(Event.Record("t"))
        assertEquals(Phase.STARTING, starting.phase)
        assertEquals(listOf(Effect.START_AUDIO), first)
        val (_, second) = starting.run(Event.AudioRecording)
        assertEquals(listOf(Effect.START_VIDEO), second)
        assertEquals(Phase.RECORDING, recording.phase)
    }

    @Test
    fun audioThatEndsBeforeRecordingNeverStartsTheCamera() {
        val (take, effects) = VideoTake().run(Event.Record("t"), Event.AudioEnded(saved = false, problem = "refused"), Event.AudioRecording)
        assertEquals(Phase.ENDED, take.phase)
        assertEquals("refused", take.problem)
        assertEquals(listOf(Effect.START_AUDIO), effects)
        assertNull(take.videoSaved)
        assertFalse(take.isClean)
    }

    @Test
    fun stopButtonStopsBothAndAFullStopIsClean() {
        val (stopping, effects) = recording.run(Event.Stop(reason = null))
        assertEquals(Phase.STOPPING, stopping.phase)
        assertEquals(listOf(Effect.STOP_VIDEO, Effect.STOP_AUDIO), effects)
        val (ended, more) = stopping.run(Event.VideoEnded(saved = true, problem = null), Event.AudioEnded(saved = true, problem = null))
        assertTrue(more.isEmpty())
        assertEquals(Phase.ENDED, ended.phase)
        assertTrue(ended.isClean)
    }

    @Test
    fun audioEndingOnItsOwnStopsTheVideoAndIsReported() {
        val (stopping, effects) = recording.run(Event.AudioEnded(saved = true, problem = "the USB interface was disconnected"))
        assertEquals(listOf(Effect.STOP_VIDEO), effects)
        val ended = stopping.run(Event.VideoEnded(saved = true, problem = null)).first
        assertEquals("the USB interface was disconnected", ended.problem)
        assertFalse(ended.isClean)
    }

    @Test
    fun cameraEndingOnItsOwnStopsTheAudioWithAGenericReasonIfNoneGiven() {
        val (stopping, effects) = recording.run(Event.VideoEnded(saved = true, problem = null))
        assertEquals(listOf(Effect.STOP_AUDIO), effects)
        assertEquals("the camera recording ended", stopping.problem)
    }

    @Test
    fun leavingTheAppIsKeptAsTheReasonEvenThoughBothFilesAreSaved() {
        val ended = recording.run(
            Event.Stop("the app left the screen"),
            Event.VideoEnded(saved = true, problem = null),
            Event.AudioEnded(saved = true, problem = null),
        ).first
        assertEquals("the app left the screen", ended.problem)
        assertTrue(ended.audioSaved == true && ended.videoSaved == true)
        assertFalse(ended.isClean)
    }

    @Test
    fun aRealProblemDuringTheStopIsStillRecorded() {
        val ended = recording.run(
            Event.Stop(null),
            Event.VideoEnded(saved = true, problem = null),
            Event.AudioEnded(saved = false, problem = "the stop was not confirmed"),
        ).first
        assertEquals("the stop was not confirmed", ended.problem)
        assertFalse(ended.isClean)
    }

    @Test
    fun recordWhileActiveAndDuplicateEventsChangeNothing() {
        assertEquals(VideoTake.Step(recording), recording.reduce(Event.Record("other")))
        assertEquals(VideoTake.Step(recording), recording.reduce(Event.AudioRecording))
        val ended = recording.run(Event.Stop(null), Event.VideoEnded(true, null), Event.AudioEnded(true, null)).first
        assertEquals(VideoTake.Step(ended), ended.reduce(Event.AudioEnded(true, null)))
        assertEquals(VideoTake.Step(ended), ended.reduce(Event.Stop(null)))
    }

    @Test
    fun stopBeforeTheCameraStartsOnlyStopsTheAudio() {
        val (take, effects) = VideoTake().run(Event.Record("t"), Event.Stop(null), Event.AudioRecording)
        assertEquals(listOf(Effect.START_AUDIO, Effect.STOP_AUDIO), effects)
        val ended = take.run(Event.AudioEnded(saved = true, problem = null)).first
        assertEquals(Phase.ENDED, ended.phase)
        assertFalse(ended.isClean)
    }

    @Test
    fun aNewTakeCanStartAfterTheLastEnded() {
        val ended = recording.run(Event.Stop(null), Event.VideoEnded(true, null), Event.AudioEnded(true, null)).first
        val (next, effects) = ended.run(Event.Record("t2"))
        assertEquals(VideoTake(Phase.STARTING, "t2", audioActive = true), next)
        assertEquals(listOf(Effect.START_AUDIO), effects)
    }

    @Test
    fun countdownRunsOnceAudioFlowsAndTheVideoStartsAtItsEnd() {
        val (counting, effects) = VideoTake().run(Event.Record("t", countdown = true), Event.AudioRecording)
        assertEquals(Phase.COUNTDOWN, counting.phase)
        assertEquals(listOf(Effect.START_AUDIO, Effect.START_COUNTDOWN), effects)
        assertTrue(counting.isActive)
        val (filming, more) = counting.run(Event.CountdownDone, Event.VideoStarted)
        assertEquals(listOf(Effect.START_VIDEO), more)
        assertEquals(Phase.RECORDING, filming.phase)
    }

    @Test
    fun stopDuringTheCountdownCancelsTheTake() {
        val counting = VideoTake().run(Event.Record("t", countdown = true), Event.AudioRecording).first
        val (stopping, effects) = counting.run(Event.Stop(null))
        assertEquals(listOf(Effect.STOP_COUNTDOWN, Effect.STOP_AUDIO), effects)
        assertTrue(stopping.cancelled)
        val ended = stopping.run(Event.CountdownDone, Event.AudioEnded(saved = true, problem = null)).first
        assertEquals(Phase.ENDED, ended.phase)
        assertTrue(ended.cancelled)
        assertNull(ended.videoSaved)
    }

    @Test
    fun audioLostDuringTheCountdownEndsTheTakeWithItsReason() {
        val counting = VideoTake().run(Event.Record("t", countdown = true), Event.AudioRecording).first
        val (ended, effects) = counting.run(Event.AudioEnded(saved = true, problem = "the USB interface was unplugged"))
        assertEquals(listOf(Effect.STOP_COUNTDOWN), effects)
        assertEquals(Phase.ENDED, ended.phase)
        assertEquals("the USB interface was unplugged", ended.problem)
        assertFalse(ended.cancelled)
    }

    @Test
    fun stopAfterTheVideoStartedIsNotACancel() {
        val stopped = recording.run(Event.Stop(null)).first
        assertFalse(stopped.cancelled)
    }
}
