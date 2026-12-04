package com.androidrecorder.capture.video

/**
 * One video take: the USB audio capture and the camera recording started and stopped as a pair.
 * Pure state: [reduce] returns the next take and the [Effect]s the caller must run. Audio starts
 * first; video starts only once audio flows from the USB interface, so a take never films with
 * the wrong sound. With [countdown] a 3-2-1 runs first while the audio warms up; the video starts at
 * its end. Stopping before the video started cancels the take ([cancelled]): nothing is kept.
 * Whichever side ends first, for any reason, ends the other.
 */
data class VideoTake(
    val phase: Phase = Phase.IDLE,
    val name: String? = null,
    val audioActive: Boolean = false,
    val videoActive: Boolean = false,
    /** Null until that side ended; true when its file is complete. */
    val audioSaved: Boolean? = null,
    val videoSaved: Boolean? = null,
    /** The first thing that went wrong, or why the take stopped other than the Stop button. */
    val problem: String? = null,
    val countdown: Boolean = false,
    /** Stopped before any video was recorded; its files are to be discarded. */
    val cancelled: Boolean = false,
) {
    enum class Phase { IDLE, STARTING, COUNTDOWN, RECORDING, STOPPING, ENDED }

    enum class Effect { START_AUDIO, START_COUNTDOWN, STOP_COUNTDOWN, START_VIDEO, STOP_AUDIO, STOP_VIDEO }

    sealed interface Event {
        data class Record(val name: String, val countdown: Boolean = false) : Event
        /** Audio flows from the requested USB input. */
        data object AudioRecording : Event
        data object CountdownDone : Event
        data class AudioEnded(val saved: Boolean, val problem: String?) : Event
        data object VideoStarted : Event
        data class VideoEnded(val saved: Boolean, val problem: String?) : Event
        /** [reason] null is the Stop button; otherwise why the take had to stop (app left, camera lost). */
        data class Stop(val reason: String?) : Event
    }

    data class Step(val take: VideoTake, val effects: List<Effect> = emptyList())

    val isActive: Boolean get() = phase == Phase.STARTING || phase == Phase.COUNTDOWN || phase == Phase.RECORDING || phase == Phase.STOPPING

    /** Both files are complete and nothing went wrong. */
    val isClean: Boolean get() = phase == Phase.ENDED && problem == null && audioSaved == true && videoSaved == true

    fun reduce(event: Event): Step = when (event) {
        is Event.Record ->
            if (isActive) Step(this) else Step(VideoTake(Phase.STARTING, event.name, audioActive = true, countdown = event.countdown), listOf(Effect.START_AUDIO))
        Event.AudioRecording -> when {
            phase != Phase.STARTING || !audioActive || videoActive -> Step(this)
            countdown -> Step(copy(phase = Phase.COUNTDOWN), listOf(Effect.START_COUNTDOWN))
            else -> Step(copy(videoActive = true), listOf(Effect.START_VIDEO))
        }
        Event.CountdownDone ->
            if (phase == Phase.COUNTDOWN) Step(copy(phase = Phase.STARTING, videoActive = true), listOf(Effect.START_VIDEO)) else Step(this)
        Event.VideoStarted ->
            if (phase == Phase.STARTING && videoActive) Step(copy(phase = Phase.RECORDING)) else Step(this)
        is Event.AudioEnded ->
            if (!audioActive) Step(this) else endSide(copy(audioActive = false, audioSaved = event.saved), event.problem, "the audio capture ended", Effect.STOP_VIDEO)
        is Event.VideoEnded ->
            if (!videoActive) Step(this) else endSide(copy(videoActive = false, videoSaved = event.saved), event.problem, "the camera recording ended", Effect.STOP_AUDIO)
        is Event.Stop -> stop(event.reason)
    }

    private fun stop(reason: String?): Step {
        if (phase != Phase.STARTING && phase != Phase.COUNTDOWN && phase != Phase.RECORDING) return Step(this)
        val effects = buildList {
            if (phase == Phase.COUNTDOWN) add(Effect.STOP_COUNTDOWN)
            if (videoActive) add(Effect.STOP_VIDEO)
            if (audioActive) add(Effect.STOP_AUDIO)
        }
        // Before the video started there is nothing worth keeping: the audio so far is only warm-up.
        val nothingFilmed = !videoActive && videoSaved == null
        return Step(copy(phase = Phase.STOPPING, problem = problem ?: reason, cancelled = nothingFilmed), effects)
    }

    /** A side that ends while the take was not stopping ended on its own: [ifUnasked] says so when it gave no reason. */
    private fun endSide(ended: VideoTake, sideProblem: String?, ifUnasked: String, stopOther: Effect): Step {
        val unasked = ifUnasked.takeIf { phase != Phase.STOPPING }
        val withProblem = ended.copy(problem = ended.problem ?: sideProblem ?: unasked)
        val countdownEffect = if (phase == Phase.COUNTDOWN) listOf(Effect.STOP_COUNTDOWN) else emptyList()
        if (!withProblem.audioActive && !withProblem.videoActive) return Step(withProblem.copy(phase = Phase.ENDED), countdownEffect)
        // The other side is still running: stop it, unless a stop is already on its way.
        val effects = countdownEffect + if (phase == Phase.STOPPING) emptyList() else listOf(stopOther)
        return Step(withProblem.copy(phase = Phase.STOPPING), effects)
    }
}
