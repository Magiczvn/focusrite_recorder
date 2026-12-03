package com.androidrecorder.capture.audio

import java.io.IOException
import java.nio.ByteBuffer

/**
 * Continues a capture in new files. [partFrames] null rotates only when a file would pass the WAV
 * size limit; otherwise a new part starts once the current one holds about [partFrames] frames
 * (rounded up to the block boundary). [openPart] creates the outputs of part 2, 3, ...; it runs on
 * the writer thread, so its I/O never touches the capture thread. [onPartReady] follows once the
 * part is the one being written; [discardPart] follows instead when the switch failed, so the
 * opened files can be deleted.
 */
class Rotation(
    val partFrames: Long?,
    val onPartReady: (part: Int) -> Unit = {},
    val discardPart: (part: Int) -> Unit = {},
    val openPart: (part: Int) -> List<WavOutput>,
) {
    init {
        require(partFrames == null || partFrames > 0) { "partFrames must be positive, was $partFrames" }
    }
}

/**
 * The files a [WavWriter] is currently writing, and the switch to the next part between two blocks,
 * so the parts are contiguous: no sample is lost or written twice. Used from the writer thread only.
 */
internal class WavParts(
    first: List<WavOutput>,
    private val sampleRate: Int,
    private val channels: Int,
    private val format: SampleFormat,
    private val maxDataBytes: Long,
    private val rotation: Rotation?,
) {
    private val partBytes = rotation?.partFrames?.let { it * channels * format.bytesPerSample }
    private var tracks: List<WavTrack> = tracksFor(first)
    private var partInputBytes = 0L
    var part = 1
        private set

    init {
        try {
            writeHeaders()
        } catch (e: Exception) {
            tracks.forEach { it.close() }
            throw e
        }
    }

    fun write(block: ByteBuffer) {
        val bytes = block.remaining()
        if (shouldRotate(bytes)) rotate()
        // After a rotation this only fails for a block larger than an empty file can hold.
        tracks.forEach { it.checkRoom(bytes) }
        tracks.forEachIndexed { index, track ->
            try {
                onTrack(track) { write(block) }
            } catch (e: IOException) {
                // All files of a writer hold the same frames, also after a failure.
                track.dropUndeclared()
                for (done in 0 until index) tracks[done].undoWrite(bytes)
                throw e
            }
        }
        partInputBytes += bytes
    }

    fun writeHeaders() = tracks.forEach { track -> onTrack(track) { writeHeader() } }

    /** Finalises and closes every file of the current part; returns the first failure. */
    fun finish(): IOException? {
        var first: IOException? = null
        for (track in tracks) {
            try {
                track.finish()
            } catch (e: IOException) {
                if (first == null) first = e.onFile(track.label)
            } finally {
                track.close()
            }
        }
        return first
    }

    private fun shouldRotate(bytes: Int): Boolean {
        if (rotation == null || partInputBytes == 0L) return false
        if (partBytes != null && partInputBytes + bytes > partBytes) return true
        return tracks.any { !it.hasRoom(bytes) }
    }

    /**
     * Opens the next part and writes its headers before finalising this one, so a failed open leaves
     * this part intact for [finish]. A part that never became current is closed and discarded.
     */
    private fun rotate() {
        val rotation = checkNotNull(rotation)
        val nextPart = part + 1
        val next = try {
            tracksFor(rotation.openPart(nextPart)).also { opened ->
                try {
                    opened.forEach { track -> onTrack(track) { writeHeader() } }
                } catch (e: Exception) {
                    opened.forEach { it.close() }
                    throw e
                }
            }
        } catch (e: Exception) {
            rotation.discardPart(nextPart)
            throw IOException("could not open part $nextPart: ${e.message ?: e.javaClass.simpleName}", e)
        }
        finish()?.let { failure ->
            next.forEach { it.close() }
            rotation.discardPart(nextPart)
            throw failure
        }
        tracks = next
        part = nextPart
        partInputBytes = 0
        rotation.onPartReady(nextPart)
    }

    private fun tracksFor(outputs: List<WavOutput>): List<WavTrack> {
        try {
            require(outputs.isNotEmpty()) { "at least one output is required" }
            return outputs.map { WavTrack(it, sampleRate, channels, format, maxDataBytes) }
        } catch (e: Exception) {
            outputs.closeAll()
            throw e
        }
    }

    private inline fun onTrack(track: WavTrack, action: WavTrack.() -> Unit) {
        try {
            track.action()
        } catch (e: IOException) {
            throw e.onFile(track.label)
        }
    }
}
