package com.androidrecorder.capture.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import com.androidrecorder.capture.audio.CaptureLog
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** What the app's video encoder reports for one recording; delivered on the main thread. */
sealed interface VideoFileEvent {
    /** The first frame (a keyframe) is in the file; [frame0Ns] is when the sensor captured it, on the BOOTTIME clock. */
    data class Started(val frame0Ns: Long) : VideoFileEvent

    /** [saved]: the file is complete and playable. [error]: why it ended other than a stop; null after a normal stop. */
    data class Finished(val saved: Boolean, val error: String?) : VideoFileEvent
}

fun interface VideoFileRecording {
    fun stop()
}

/**
 * One camera surface feeding a MediaCodec H.264 encoder, alive while the camera streams into it. The
 * encoder runs all the time so a recording starts without encoder start-up: when idle its output is
 * dropped. A recording starts on a keyframe requested at [begin] and every frame keeps the sensor
 * timing, so its first frame's capture time is known exactly. The muxer is only touched on the drain thread.
 */
internal class VideoEncoderSession(size: Size, frameRate: Int, private val uptimeBase: Boolean) {
    private class Job(val file: File, val onEvent: (VideoFileEvent) -> Unit) {
        val stopRequested = AtomicBoolean(false)
    }

    private val main = Handler(Looper.getMainLooper())
    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val surface: Surface
    private val closed = AtomicBoolean(false)
    private val pending = AtomicReference<Job?>(null)
    @Volatile var rotationDegrees: Int = 0

    init {
        try {
            configure(codec, size, frameRate)
            surface = codec.createInputSurface()
            codec.start()
        } catch (e: Exception) {
            // Hardware encoder instances are few: never leak one that failed to set up.
            codec.release()
            throw e
        }
        thread(name = "video-encoder") { drainLoop() }
    }

    /** Main thread. The file starts at the next keyframe, which is requested now. */
    fun begin(file: File, onEvent: (VideoFileEvent) -> Unit): VideoFileRecording {
        check(!closed.get()) { "the camera is not streaming" }
        val job = Job(file, onEvent)
        check(pending.compareAndSet(null, job)) { "a recording is already running" }
        try {
            check(!closed.get()) { "the camera is not streaming" }
            codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        } catch (e: Exception) {
            // Never leave a job behind that no drain loop will finish: it would block every later take.
            pending.compareAndSet(job, null)
            throw e
        }
        return VideoFileRecording { job.stopRequested.set(true) }
    }

    /** The camera released the surface: a running recording ends as failed, the encoder is released. */
    fun close() {
        closed.set(true)
    }

    private fun drainLoop() {
        val info = MediaCodec.BufferInfo()
        var format: MediaFormat? = null
        var writer: Writer? = null
        var failure: String? = "the camera closed"
        try {
            while (!closed.get()) {
                val job = pending.get()
                if (job != null && job.stopRequested.get()) {
                    finish(job, writer, null)
                    writer = null
                    continue
                }
                val index = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
                if (index < 0) continue
                val isData = info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                if (job != null && isData) {
                    try {
                        if (writer == null && info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) {
                            writer = Writer(job.file, checkNotNull(format) { "no encoder format" }, rotationDegrees, info.presentationTimeUs)
                            val frame0Ns = toBootNs(info.presentationTimeUs)
                            CaptureLog.line("video_file_started", "file" to job.file.name, "frame0Ns" to frame0Ns, "rotation" to rotationDegrees)
                            main.post { job.onEvent(VideoFileEvent.Started(frame0Ns)) }
                        }
                        writer?.write(checkNotNull(codec.getOutputBuffer(index)), info)
                    } catch (e: Exception) {
                        // A file problem (storage full) ends this recording; the encoder keeps running for the next one.
                        CaptureLog.line("video_write_failed", "cause" to e.javaClass.simpleName, "detail" to e.message)
                        finish(job, writer, "the video could not be written")
                        writer = null
                    }
                }
                codec.releaseOutputBuffer(index, false)
            }
        } catch (e: Exception) {
            failure = if (e is MediaCodec.CodecException || e is IllegalStateException) "the video encoder failed" else "the video could not be written"
            CaptureLog.line("video_encoder_failed", "cause" to e.javaClass.simpleName, "detail" to e.message)
        } finally {
            // Closed first, so a begin() racing with this exit is refused instead of left pending.
            closed.set(true)
            pending.get()?.let { finish(it, writer, failure) }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            surface.release()
        }
    }

    private fun finish(job: Job, writer: Writer?, error: String?) {
        val saved = writer?.close() == true
        if (!saved) job.file.delete()
        val reason = error ?: if (writer == null) "no video was recorded" else null
        CaptureLog.line("video_file_finished", "file" to job.file.name, "saved" to saved, "frames" to writer?.frames, "error" to reason)
        pending.set(null)
        main.post { job.onEvent(VideoFileEvent.Finished(saved, reason)) }
    }

    /** Sensor timestamps reach the encoder on the uptime clock here; the take's other clock is BOOTTIME. */
    private fun toBootNs(ptsUs: Long): Long =
        ptsUs * 1000 + if (uptimeBase) SystemClock.elapsedRealtimeNanos() - System.nanoTime() else 0

    /** The camera file: video only, timestamps from the first frame. */
    private class Writer(file: File, format: MediaFormat, rotation: Int, private val firstUs: Long) {
        private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val track: Int
        var frames = 0
            private set

        init {
            try {
                muxer.setOrientationHint(rotation)
                track = muxer.addTrack(format)
                muxer.start()
            } catch (e: Exception) {
                muxer.release()
                throw e
            }
        }

        fun write(data: java.nio.ByteBuffer, info: MediaCodec.BufferInfo) {
            info.presentationTimeUs -= firstUs
            muxer.writeSampleData(track, data, info)
            frames++
        }

        fun close(): Boolean = runCatching { muxer.stop() }.isSuccess.also { runCatching { muxer.release() } }
    }

    private companion object {
        const val DEQUEUE_TIMEOUT_US = 10_000L
        const val BIT_RATE = 17_000_000
        const val I_FRAME_INTERVAL_S = 1

        fun configure(codec: MediaCodec, size: Size, frameRate: Int) {
            val base = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL_S)
            }
            val high = MediaFormat(base).apply {
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
                setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel4)
            }
            // High profile like the CameraX files; Baseline/Main if this encoder refuses it.
            runCatching { codec.configure(high, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
                .onFailure { codec.reset(); codec.configure(base, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
        }
    }
}
