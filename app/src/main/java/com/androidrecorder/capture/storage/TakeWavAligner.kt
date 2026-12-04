package com.androidrecorder.capture.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import com.androidrecorder.capture.audio.CaptureLog
import com.androidrecorder.capture.audio.SampleFormat
import com.androidrecorder.capture.audio.WavHeader
import com.androidrecorder.capture.audio.WavHeaderReader
import com.androidrecorder.capture.audio.WavInfo
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

/**
 * Makes a video take's WAV start where its MP4 starts, so both line up at 0 in an editor: drops the
 * warm-up before the first video frame, or pads silence when the sound started after it.
 *
 * The only copy is never at risk: the original is renamed "<take>-uncut.wav" first, the aligned copy is
 * written under the take's name and published, and only then is the original deleted. Any failure puts
 * the original back; a crash in between leaves it as "-uncut".
 */
class TakeWavAligner(private val resolver: ContentResolver) {
    /** Returns true when the WAV now starts with the MP4's first frame. */
    fun align(take: TakeName, leadFrames: Long): Boolean {
        if (leadFrames == 0L) return true
        val wavs = VideoStore.takeWavs(resolver, take)
        if (wavs.size != 1) return skipped(take, "parts=${wavs.size}")
        val original = wavs.single()
        val info = readInfo(original) ?: return skipped(take, "unreadable header")
        if (info.formatTag != SampleFormat.PCM_16.formatTag.toInt() || info.bitsPerSample != 16) return skipped(take, "not 16-bit PCM")
        val name = "${take.session}.wav"
        val keptBytes = info.availableDataBytes - info.availableDataBytes % info.frameBytes
        val dataBytes = keptBytes - leadFrames * info.frameBytes
        if (dataBytes <= 0 || dataBytes > WavHeader.MAX_DATA_BYTES) return skipped(take, "lead $leadFrames frames leaves no audio")

        rename(original, "${take.session}-uncut.wav")
        var aligned: Uri? = null
        return try {
            aligned = createPending(take, name)
            write(original, aligned, info, keptBytes, leadFrames, dataBytes)
            resolver.update(aligned, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            resolver.delete(original, null, null)
            CaptureLog.line("wav_aligned", "take" to take.session, "leadFrames" to leadFrames, "dataBytes" to dataBytes)
            true
        } catch (e: Exception) {
            aligned?.let { runCatching { resolver.delete(it, null, null) } }
            runCatching { rename(original, name) }
            CaptureLog.line("wav_align_failed", "take" to take.session, "cause" to e.javaClass.simpleName, "detail" to e.message)
            false
        }
    }

    private fun write(original: Uri, aligned: Uri, info: WavInfo, keptBytes: Long, leadFrames: Long, dataBytes: Long) {
        val input = resolver.openInputStream(original) ?: throw IOException("cannot read the WAV")
        val output = resolver.openOutputStream(aligned, "w") ?: throw IOException("cannot write the aligned WAV")
        input.use { src ->
            output.buffered(BUFFER_BYTES).use { dst ->
                dst.write(WavHeader.build(dataBytes, info.sampleRate, info.channels, SampleFormat.PCM_16).array())
                if (leadFrames < 0) writeZeros(dst, -leadFrames * info.frameBytes)
                val skip = info.dataOffset + maxOf(leadFrames, 0L) * info.frameBytes
                skipFully(src, skip)
                copy(src, dst, keptBytes - maxOf(leadFrames, 0L) * info.frameBytes)
            }
        }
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

    private fun rename(uri: Uri, name: String) {
        val values = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, name) }
        if (resolver.update(uri, values, null, null) != 1) throw IOException("could not rename the WAV to $name")
    }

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
        CaptureLog.line("wav_align_skipped", "take" to take.session, "why" to why)
        return false
    }

    private companion object {
        const val BUFFER_BYTES = 256 * 1024

        fun skipFully(src: InputStream, bytes: Long) {
            var left = bytes
            while (left > 0) {
                val skipped = src.skip(left)
                if (skipped <= 0) throw IOException("the WAV ended early")
                left -= skipped
            }
        }

        fun copy(src: InputStream, dst: OutputStream, bytes: Long) {
            val buffer = ByteArray(BUFFER_BYTES)
            var left = bytes
            while (left > 0) {
                val count = src.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (count < 0) throw IOException("the WAV ended early")
                dst.write(buffer, 0, count)
                left -= count
            }
        }

        fun writeZeros(dst: OutputStream, bytes: Long) {
            val zeros = ByteArray(BUFFER_BYTES)
            var left = bytes
            while (left > 0) {
                val count = minOf(left, zeros.size.toLong()).toInt()
                dst.write(zeros, 0, count)
                left -= count
            }
        }
    }
}
