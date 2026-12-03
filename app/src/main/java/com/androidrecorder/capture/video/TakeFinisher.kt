package com.androidrecorder.capture.video

import android.content.Context
import android.net.Uri
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.storage.TakeName
import com.androidrecorder.capture.storage.VideoStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Turns a finished take into its published MP4: the camera's silent video plus the take's WAV as AAC.
 * If the sound cannot be added the video is published alone and the reason returned; the WAV is never
 * touched. The camera file is deleted only once an MP4 is published, so a failure leaves it for a retry.
 */
class TakeFinisher(private val context: Context) {
    sealed interface Result {
        val uri: Uri?

        data class WithSound(override val uri: Uri) : Result
        data class VideoOnly(override val uri: Uri, val reason: String) : Result
        data class Failed(val reason: String) : Result {
            override val uri: Uri? = null
        }
    }

    suspend fun finish(take: TakeName, withSound: Boolean, audioLeadUs: Long, onProgress: (Float) -> Unit): Result =
        withContext(Dispatchers.Default) {
            val video = VideoStore.cameraFile(context, take)
            if (!video.exists() || video.length() == 0L) return@withContext Result.Failed("the camera file is missing")
            val soundProblem = if (withSound) {
                runCatching { return@withContext Result.WithSound(publish(take, video, sound(take), audioLeadUs, onProgress)) }
                    .exceptionOrNull()
                    ?.also { if (it is CancellationException) throw it }
                    ?.let { describe(it) }
            } else {
                "the sound was not saved"
            }
            ensureActive()
            CaptureLog.line("mux_without_sound", "take" to take.session, "reason" to soundProblem)
            try {
                Result.VideoOnly(publish(take, video, null, 0, onProgress), soundProblem ?: "unknown")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CaptureLog.line("mux_failed", "take" to take.session, "cause" to e.javaClass.simpleName, "detail" to e.message)
                Result.Failed(describe(e))
            }
        }

    private fun sound(take: TakeName): PcmSource {
        val resolver = context.contentResolver
        val uris = VideoStore.takeWavs(resolver, take)
        if (uris.isEmpty()) throw IOException("the take's WAV was not found")
        return PcmSource(uris.map { uri ->
            val size = resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: throw IOException("cannot open $uri")
            WavPart(size) { resolver.openInputStream(uri)?.buffered() ?: throw IOException("cannot open $uri") }
        })
    }

    private suspend fun publish(take: TakeName, video: File, audio: PcmSource?, audioLeadUs: Long, onProgress: (Float) -> Unit): Uri {
        val resolver = context.contentResolver
        val uri = VideoStore.createFinal(resolver, take)
        val scope = currentCoroutineContext()
        try {
            val started = System.nanoTime()
            resolver.openFileDescriptor(uri, "rw").use { fd ->
                checkNotNull(fd) { "cannot open the new MP4" }
                VideoMuxer.mux(video, audio, audioLeadUs, fd.fileDescriptor, onProgress) { !scope.isActive }
            }
            scope.ensureActive()
            VideoStore.publish(resolver, uri)
            video.delete()
            CaptureLog.line("mux_done", "take" to take.session, "withSound" to (audio != null), "audioLeadUs" to audioLeadUs, "ms" to (System.nanoTime() - started) / 1_000_000)
            return uri
        } catch (e: Throwable) {
            runCatching { audio?.close() }
            VideoStore.discard(resolver, uri)
            CaptureLog.line("mux_attempt_failed", "take" to take.session, "withSound" to (audio != null), "cause" to e.javaClass.simpleName, "detail" to e.message)
            throw e
        }
    }

    private fun describe(e: Throwable): String = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}
