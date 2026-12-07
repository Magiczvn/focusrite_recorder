package com.androidrecorder.capture.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import com.androidrecorder.capture.audio.CaptureLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What is playing: one file, identified by its MediaStore id. */
data class PlaybackState(
    val fileId: Long? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val error: String? = null,
)

/** One [MediaPlayer] for the recordings list. Main thread only; [release] it in `onCleared`. */
class PlaybackController(private val context: Context, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = mutableState.asStateFlow()

    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var ticker: Job? = null

    /** Applies to the next file and, immediately, to the one playing. */
    var output: PlaybackOutput = PlaybackOutput.INTERFACE
        set(value) {
            field = value
            player?.setPreferredDevice(value.resolve(audio))
        }

    /** Plays [uri] from the start, or toggles pause if [fileId] is already loaded. */
    fun toggle(fileId: Long, uri: Uri) {
        val current = player
        if (current != null && mutableState.value.fileId == fileId) {
            if (current.isPlaying) current.pause() else current.start()
            publish()
            return
        }
        stop()
        val created = MediaPlayer()
        try {
            created.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            created.setDataSource(context, uri)
            created.setPreferredDevice(output.resolve(audio))
            created.setOnCompletionListener { publish() }
            created.setOnErrorListener { _, what, extra ->
                fail("playback error $what/$extra")
                true
            }
            created.prepare()
            created.start()
        } catch (e: Exception) {
            created.release()
            fail("cannot play this file: ${e.message ?: e.javaClass.simpleName}")
            mutableState.value = mutableState.value.copy(fileId = fileId)
            return
        }
        player = created
        mutableState.value = PlaybackState(fileId = fileId)
        publish()
        ticker = scope.launch {
            while (isActive) {
                publish()
                delay(TICK_MS)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs.coerceAtLeast(0).toInt())
        publish()
    }

    fun stop() {
        ticker?.cancel()
        ticker = null
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        mutableState.value = PlaybackState()
    }

    fun release() = stop()

    private fun publish() {
        val p = player ?: return
        mutableState.value = mutableState.value.copy(
            playing = p.isPlaying,
            positionMs = p.currentPosition.toLong(),
            durationMs = p.duration.toLong().coerceAtLeast(0),
            error = null,
        )
    }

    private fun fail(message: String) {
        CaptureLog.line("playback_failed", "message" to message)
        stop()
        mutableState.value = PlaybackState(error = message)
    }

    private companion object {
        const val TICK_MS = 200L
    }
}
