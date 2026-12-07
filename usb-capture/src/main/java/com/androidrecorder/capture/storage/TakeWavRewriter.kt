package com.androidrecorder.capture.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.ChannelLevels
import com.androidrecorder.capture.audio.PeakNormalizer
import com.androidrecorder.capture.audio.SampleFormat
import com.androidrecorder.capture.audio.WavHeader
import com.androidrecorder.capture.audio.WavHeaderReader
import com.androidrecorder.capture.audio.WavInfo
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Rewrites a take's WAV files in one pass: a video take's WAV is cut or padded to start with its MP4, a
 * stereo take whose other input was empty keeps its live channel alone, as mono (see [ChannelLevels]), and
 * a normalised take is scaled by one gain (see [PeakNormalizer]).
 *
 * The original is never touched until a complete copy exists: the copy is written as a pending entry
 * ("<take>-rewrite[-partNN].wav", hidden while pending), the original is deleted, and only then does the copy
 * take the original's name and get published. A failure before the delete drops the copy; one after it
 * publishes the copy under the temporary name. The original is never renamed: right after a capture the
 * media scanner may still be indexing it, and a rename racing that scan lost the file's entry (S22, 2026-12-04).
 * 16-bit PCM only. Blocking.
 */
class TakeWavRewriter(private val resolver: ContentResolver) {
    private class Source(val uri: Uri, val name: String, val info: WavInfo) {
        val frames: Long get() = info.availableDataBytes / info.frameBytes
    }

    /** Levels of every part of the take's [track] (null: the stereo file), or null (logged) when they cannot be read. */
    fun scan(take: TakeName, track: String? = null): ChannelLevels? {
        val sources = sources(take, track) ?: return null
        val levels = ChannelLevels(sources.first().info.channels)
        for (source in sources) {
            val input = resolver.openInputStream(source.uri) ?: return null.also { skipped(take, "cannot read ${source.name}") }
            input.use {
                WavStreams.skipFully(it, source.info.dataOffset)
                WavStreams.scan(it.buffered(), source.frames, levels)
            }
        }
        val rms = (0 until levels.channels).joinToString("/") { String.format(Locale.ROOT, "%.1f", levels.rmsDbfs(it)) }
        val peak = (0 until levels.channels).joinToString("/") { String.format(Locale.ROOT, "%.1f", levels.peakDbfs(it)) }
        CaptureLog.line(
            "take_levels", "take" to take.session, "track" to track, "rmsDbfs" to rms, "peakDbfs" to peak,
            "frames" to levels.frames, "liveChannel" to levels.liveChannel()?.plus(1),
        )
        return levels
    }

    /**
     * Video take: the WAV starts with the MP4's first frame; with [channel] it holds that channel alone, and
     * with [gain] (linear) every sample is scaled.
     */
    fun align(take: TakeName, leadFrames: Long, channel: Int?, gain: Double?): Boolean {
        if (leadFrames == 0L && channel == null && gain == null) return true
        val source = sources(take)?.singleOrNull() ?: return skipped(take, "not one readable part")
        return rewrite(take, source, leadFrames, channel, gain)
    }

    /** Audio take: every part of [track] keeps [channel] alone (null: all) and is scaled by [gain]. True when all were rewritten. */
    fun rewriteTrack(take: TakeName, track: String?, channel: Int?, gain: Double?): Boolean {
        if (channel == null && gain == null) return true
        val sources = sources(take, track) ?: return false
        // Every part is tried, so one failure does not leave the parts after it unconverted for no reason.
        return sources.map { rewrite(take, it, 0, channel, gain) }.all { it }
    }

    private fun rewrite(take: TakeName, source: Source, leadFrames: Long, channel: Int?, gain: Double?): Boolean {
        val info = source.info
        val channels = if (channel == null) info.channels else 1
        val outFrameBytes = channels * BYTES_PER_SAMPLE
        val dataBytes = (source.frames - leadFrames) * outFrameBytes
        if (dataBytes <= 0 || dataBytes > WavHeader.MAX_DATA_BYTES) return skipped(take, "lead $leadFrames frames leaves no audio")

        val parsed = RecordingName.parse(source.name)
        val tempName = RecordingStore.fileName("${parsed.session}-rewrite", parsed.part, parsed.track)
        var written: Uri? = null
        var originalDeleted = false
        return try {
            written = createPending(take, tempName)
            val input = resolver.openInputStream(source.uri) ?: throw IOException("cannot read the WAV")
            val output = resolver.openOutputStream(written, "w") ?: throw IOException("cannot write the new WAV")
            input.use { src ->
                output.buffered(BUFFER_BYTES).use { dst ->
                    dst.write(WavHeader.build(dataBytes, info.sampleRate, channels, SampleFormat.PCM_16).array())
                    if (leadFrames < 0) WavStreams.writeZeros(dst, -leadFrames * outFrameBytes)
                    val skipFrames = maxOf(leadFrames, 0L)
                    WavStreams.skipFully(src, info.dataOffset + skipFrames * info.frameBytes)
                    WavStreams.copyFrames(src.buffered(BUFFER_BYTES), dst, source.frames - skipFrames, info.channels, channel, gain)
                }
            }
            if (resolver.delete(source.uri, null, null) != 1) throw IOException("could not replace ${source.name}")
            originalDeleted = true
            publish(written, source.name)
            val gainDb = gain?.let { String.format(Locale.ROOT, "%.1f", PeakNormalizer.toDb(it)) }
            CaptureLog.line(
                "wav_rewritten", "file" to source.name, "leadFrames" to leadFrames, "channel" to channel?.plus(1),
                "gainDb" to gainDb, "dataBytes" to dataBytes,
            )
            true
        } catch (e: Exception) {
            // Before the delete the original is intact and the copy is dropped; after it the copy is the only one.
            if (!originalDeleted) written?.let { runCatching { resolver.delete(it, null, null) } }
            else written?.let { runCatching { publish(it, null) } }
            CaptureLog.line("wav_rewrite_failed", "file" to source.name, "originalDeleted" to originalDeleted, "cause" to e.javaClass.simpleName, "detail" to e.message)
            false
        }
    }

    /** Makes [uri] visible, renamed to [name] when given. */
    private fun publish(uri: Uri, name: String?) {
        val values = ContentValues().apply {
            name?.let { put(MediaStore.Audio.Media.DISPLAY_NAME, it) }
            put(MediaStore.Audio.Media.IS_PENDING, 0)
        }
        if (resolver.update(uri, values, null, null) != 1) throw IOException("could not publish ${name ?: uri}")
    }

    /** The take's [track] files in part order, or null (logged) when any is not readable 16-bit PCM of the same layout. */
    private fun sources(take: TakeName, track: String? = null): List<Source>? {
        val uris = VideoStore.takeWavs(resolver, take, track)
        if (uris.isEmpty()) return null.also { skipped(take, "no WAV") }
        val sources = uris.map { uri ->
            val name = displayName(uri) ?: return null.also { skipped(take, "no name for $uri") }
            val info = readInfo(uri) ?: return null.also { skipped(take, "unreadable header: $name") }
            if (info.formatTag != SampleFormat.PCM_16.formatTag.toInt() || info.bitsPerSample != 16) return null.also { skipped(take, "not 16-bit PCM: $name") }
            Source(uri, name, info)
        }
        if (sources.any { it.info.channels != sources.first().info.channels }) return null.also { skipped(take, "parts differ in channels") }
        return sources
    }

    private fun createPending(take: TakeName, name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, take.folder.relativeDir)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        return resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("MediaStore refused to create $name")
    }

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    private fun readInfo(uri: Uri): WavInfo? = runCatching {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            java.io.FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                val head = ByteBuffer.allocate(WavHeaderReader.PROBE_BYTES)
                while (head.hasRemaining() && channel.read(head) > 0) Unit
                head.flip()
                WavHeaderReader.parse(head, channel.size())
            }
        }
    }.getOrNull()

    private fun skipped(take: TakeName, why: String): Boolean {
        CaptureLog.line("wav_rewrite_skipped", "take" to take.session, "why" to why)
        return false
    }

    private companion object {
        const val BUFFER_BYTES = 256 * 1024
        const val BYTES_PER_SAMPLE = 2
    }
}
