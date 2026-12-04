package com.androidrecorder.capture.video

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Copies the camera's video track and adds the take's sound as AAC, writing samples in timestamp order
 * so MediaMuxer never has to hold a whole track in memory. Sound past the last video frame is left out
 * (the WAV keeps it). Blocking; run it off the main thread.
 */
object VideoMuxer {
    /**
     * [audioLeadFrames] is how many sound frames came before the first video frame: they are dropped
     * from the start of the sound; a negative value delays the sound by that many frames instead. [audio] null writes the
     * video alone. [onProgress] gets 0..1 by video time. [isCancelled] is checked between samples.
     */
    fun mux(
        video: File,
        audio: PcmSource?,
        audioLeadFrames: Long,
        output: FileDescriptor,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ) {
        val extractor = MediaExtractor()
        var encoder: AacEncoder? = null
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(video.path)
            val videoTrack = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).mime()?.startsWith("video/") == true }
                ?: throw IOException("the camera file has no video track")
            extractor.selectTrack(videoTrack)
            val videoFormat = extractor.getTrackFormat(videoTrack)
            val durationUs = videoFormat.longOr(MediaFormat.KEY_DURATION, 0)

            val out = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            out.setOrientationHint(videoFormat.intOr(MediaFormat.KEY_ROTATION, 0))
            val videoOut = out.addTrack(videoFormat)
            val audioShiftUs = if (audio != null) prepareAudio(audio, audioLeadFrames) else 0L
            val enc = audio?.let { AacEncoder(it).also { e -> encoder = e } }
            val audioOut = enc?.let { out.addTrack(it.awaitFormat()) }
            out.start()

            val buffer = ByteBuffer.allocateDirect(videoFormat.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, DEFAULT_VIDEO_SAMPLE_BYTES))
            val videoInfo = MediaCodec.BufferInfo()
            var hasVideo = readVideo(extractor, buffer, videoInfo)
            var pendingAudio = enc?.next()
            var lastVideoUs = 0L
            while (hasVideo || pendingAudio != null) {
                if (isCancelled()) throw IOException("cancelled")
                val audioUs = pendingAudio?.let { it.info.presentationTimeUs + audioShiftUs }
                val writeVideo = hasVideo && (audioUs == null || videoInfo.presentationTimeUs <= audioUs)
                if (writeVideo) {
                    out.writeSampleData(videoOut, buffer, videoInfo)
                    lastVideoUs = videoInfo.presentationTimeUs
                    if (durationUs > 0) onProgress((lastVideoUs.toFloat() / durationUs).coerceIn(0f, 1f))
                    hasVideo = readVideo(extractor, buffer, videoInfo)
                } else {
                    val sample = checkNotNull(pendingAudio)
                    // Sound past the video's end would only lengthen the file with a frozen frame.
                    if (!hasVideo && checkNotNull(audioUs) > lastVideoUs + MAX_AUDIO_TAIL_US) break
                    sample.info.presentationTimeUs = checkNotNull(audioUs)
                    out.writeSampleData(checkNotNull(audioOut), sample.data, sample.info)
                    pendingAudio = enc?.next()
                }
            }
            out.stop()
            onProgress(1f)
        } finally {
            runCatching { muxer?.release() }
            runCatching { encoder?.close() } // closes the PcmSource too
            if (encoder == null) runCatching { audio?.close() }
            extractor.release()
        }
    }

    /** Drops the sound that came before the first video frame; returns how far to delay what is left. */
    private fun prepareAudio(audio: PcmSource, audioLeadFrames: Long): Long {
        if (audioLeadFrames <= 0) return -audioLeadFrames * 1_000_000L / audio.sampleRate
        audio.skipFrames(audioLeadFrames)
        return 0L
    }

    private fun readVideo(extractor: MediaExtractor, buffer: ByteBuffer, info: MediaCodec.BufferInfo): Boolean {
        buffer.clear()
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) return false
        info.set(0, size, extractor.sampleTime, if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        extractor.advance()
        return true
    }

    private fun MediaFormat.mime(): String? = getString(MediaFormat.KEY_MIME)
    private fun MediaFormat.intOr(key: String, fallback: Int): Int = if (containsKey(key)) getInteger(key) else fallback
    private fun MediaFormat.longOr(key: String, fallback: Long): Long = if (containsKey(key)) getLong(key) else fallback

    private const val DEFAULT_VIDEO_SAMPLE_BYTES = 4 * 1024 * 1024
    private const val MAX_AUDIO_TAIL_US = 100_000L
}
