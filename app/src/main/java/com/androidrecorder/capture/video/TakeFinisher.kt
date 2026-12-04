package com.androidrecorder.capture.video

import android.content.Context
import android.net.Uri
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.PeakNormalizer
import com.androidrecorder.capture.storage.TakeName
import com.androidrecorder.capture.storage.TakeWavRewriter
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
 * touched. When one of the take's two inputs was empty, the sound (MP4 and WAV) is the live input alone,
 * as mono, so it plays in both ears. The camera file is deleted only once an MP4 is published, so a failure leaves it for a retry.
 */
class TakeFinisher(private val context: Context) {
    sealed interface Result {
        val uri: Uri?

        /**
         * [synced]: the sound was placed by the clocks; false means it starts with the picture, unmeasured.
         * [wavAligned]: the WAV now starts with the MP4 (false: it was kept as recorded).
         * [monoChannel]: the sound is this channel (0-based) alone (chosen, or the other input was empty); null: stereo.
         * [gainDb]: the peak normalisation applied to the MP4's sound and the WAV; null: as recorded.
         */
        data class WithSound(
            override val uri: Uri,
            val synced: Boolean,
            val wavAligned: Boolean = synced,
            val monoChannel: Int? = null,
            val gainDb: Double? = null,
        ) : Result
        data class VideoOnly(override val uri: Uri, val reason: String) : Result
        data class Failed(val reason: String) : Result {
            override val uri: Uri? = null
        }
    }

    /**
     * [audioLeadFrames] from [TakeTimeline]; null when the clocks could not place the sound. [channel]: the
     * input the user chose (0-based), kept alone; null keeps both unless one of them turns out empty.
     * [normalize]: raise the take's peak to [PeakNormalizer.TARGET_PEAK_DBFS].
     */
    suspend fun finish(
        take: TakeName,
        withSound: Boolean,
        audioLeadFrames: Long?,
        channel: Int?,
        normalize: Boolean,
        onProgress: (Float) -> Unit,
    ): Result =
        withContext(Dispatchers.Default) {
            val video = VideoStore.cameraFile(context, take)
            if (!video.exists() || video.length() == 0L) return@withContext Result.Failed("the camera file is missing")
            val soundProblem = if (withSound) {
                runCatching {
                    val rewriter = TakeWavRewriter(context.contentResolver)
                    // A failed scan only costs the mono conversion and the normalisation: the take stays as recorded.
                    val levels = if (channel == null || normalize) runCatching { rewriter.scan(take) }.getOrNull() else null
                    val live = channel ?: levels?.liveChannel()
                    val gainDb = if (normalize) levels?.let { PeakNormalizer.gainDb(it.peakDbfs(live)) } else null
                    val gain = gainDb?.let(PeakNormalizer::linear)
                    val uri = publish(take, video, sound(take, live, gain), audioLeadFrames ?: 0, onProgress)
                    // The WAV follows the MP4's start, channels and gain; if that fails it stays as recorded.
                    val rewritten = runCatching { rewriter.align(take, audioLeadFrames ?: 0, live, gain) }.getOrDefault(false)
                    val synced = audioLeadFrames != null
                    return@withContext Result.WithSound(uri, synced, wavAligned = synced && rewritten, monoChannel = live, gainDb = gainDb)
                }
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

    private fun sound(take: TakeName, onlyChannel: Int?, gain: Double?): PcmSource {
        val resolver = context.contentResolver
        val uris = VideoStore.takeWavs(resolver, take)
        if (uris.isEmpty()) throw IOException("the take's WAV was not found")
        return PcmSource(uris.map { uri ->
            val size = resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: throw IOException("cannot open $uri")
            WavPart(size) { resolver.openInputStream(uri)?.buffered() ?: throw IOException("cannot open $uri") }
        }, onlyChannel, gain)
    }

    private suspend fun publish(take: TakeName, video: File, audio: PcmSource?, audioLeadFrames: Long, onProgress: (Float) -> Unit): Uri {
        val resolver = context.contentResolver
        val uri = VideoStore.createFinal(resolver, take)
        val scope = currentCoroutineContext()
        try {
            val started = System.nanoTime()
            resolver.openFileDescriptor(uri, "rw").use { fd ->
                checkNotNull(fd) { "cannot open the new MP4" }
                VideoMuxer.mux(video, audio, audioLeadFrames, fd.fileDescriptor, onProgress) { !scope.isActive }
            }
            scope.ensureActive()
            VideoStore.publish(resolver, uri)
            video.delete()
            CaptureLog.line("mux_done", "take" to take.session, "withSound" to (audio != null), "audioLeadFrames" to audioLeadFrames, "ms" to (System.nanoTime() - started) / 1_000_000)
            return uri
        } catch (e: Throwable) {
            runCatching { audio?.close() }
            VideoStore.discard(resolver, uri)
            CaptureLog.line("mux_attempt_failed", "take" to take.session, "withSound" to (audio != null), "cause" to e.javaClass.simpleName, "detail" to e.message)
            throw e
        }
    }

    /** A cancelled take: its camera file and its warm-up WAV are not recordings; nothing is kept. */
    suspend fun discard(take: TakeName) = withContext(Dispatchers.IO) {
        VideoStore.cameraFile(context, take).delete()
        VideoStore.takeWavs(context.contentResolver, take).forEach { runCatching { context.contentResolver.delete(it, null, null) } }
        CaptureLog.line("video_take_discarded", "take" to take.session)
    }

    private fun describe(e: Throwable): String = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}
