package com.androidrecorder.capture.video

import com.androidrecorder.capture.audio.PeakNormalizer
import com.androidrecorder.capture.audio.SampleFormat
import com.androidrecorder.capture.audio.WavHeaderReader
import com.androidrecorder.capture.audio.WavInfo
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/** One WAV file of a take: [open] gives a fresh stream from the start, [size] is the file size in bytes. */
class WavPart(val size: Long, val open: () -> InputStream)

/**
 * The PCM16 frames of a take's WAV parts as one continuous stream. Every part must be 16-bit PCM with
 * the same rate and channel count. Reads the data the file actually holds, so a part whose header was
 * not finalised (killed process) still counts up to its last whole frame. With [onlyChannel] the stream
 * is that channel alone, as mono ([channels] is 1). With [gain] (linear) every sample is scaled, rounded and clamped.
 */
class PcmSource(
    private val parts: List<WavPart>,
    private val onlyChannel: Int? = null,
    private val gain: Double? = null,
) : Closeable {
    private var index = -1
    private var stream: InputStream? = null
    private var pending: ByteArray = ByteArray(0)
    private var pendingAt = 0
    private var remaining = 0L

    var sampleRate = 0
        private set
    /** Channels in the files. */
    private var fileChannels = 0
    private val fileFrameBytes: Int get() = fileChannels * BYTES_PER_SAMPLE
    private var interleaved = ByteArray(0)

    /** Channels this source delivers: the files' count, or 1 with [onlyChannel]. */
    val channels: Int get() = if (onlyChannel == null) fileChannels else 1
    val frameBytes: Int get() = channels * BYTES_PER_SAMPLE

    init {
        require(parts.isNotEmpty()) { "a take needs at least one WAV part" }
        if (!nextPart()) throw IOException("the take's WAV holds no audio")
        if (onlyChannel != null && onlyChannel !in 0 until fileChannels) {
            close()
            throw IOException("channel ${onlyChannel + 1} is not in a $fileChannels-channel take")
        }
    }

    /** Fills [dst] from its position with whole frames; returns the bytes read, or -1 at the end of the take. */
    fun read(dst: ByteArray, offset: Int = 0, length: Int = dst.size - offset): Int {
        val count = readChannels(dst, offset, length)
        if (count > 0) gain?.let { PeakNormalizer.apply(dst, offset, count, it) }
        return count
    }

    private fun readChannels(dst: ByteArray, offset: Int, length: Int): Int {
        val channel = onlyChannel ?: return readFrames(dst, offset, length)
        val frames = length / BYTES_PER_SAMPLE
        require(frames > 0) { "room for at least one frame is needed" }
        if (interleaved.size < frames * fileFrameBytes) interleaved = ByteArray(frames * fileFrameBytes)
        val count = readFrames(interleaved, 0, frames * fileFrameBytes)
        if (count < 0) return -1
        val got = count / fileFrameBytes
        var from = channel * BYTES_PER_SAMPLE
        for (i in 0 until got) {
            dst[offset + 2 * i] = interleaved[from]
            dst[offset + 2 * i + 1] = interleaved[from + 1]
            from += fileFrameBytes
        }
        return got * BYTES_PER_SAMPLE
    }

    /** Whole frames as stored in the files. */
    private fun readFrames(dst: ByteArray, offset: Int, length: Int): Int {
        val wanted = length - length % fileFrameBytes
        require(wanted > 0) { "room for at least one frame is needed" }
        var filled = 0
        while (filled < wanted) {
            if (remaining == 0L && !nextPart()) break
            val count = readCurrent(dst, offset + filled, minOf((wanted - filled).toLong(), remaining).toInt())
            if (count < 0) throw IOException("part ${index + 1} ended before its data size")
            filled += count
            remaining -= count
        }
        return if (filled == 0) -1 else filled
    }

    /** Drops [frames] from the start of what is left; returns the frames actually skipped. */
    fun skipFrames(frames: Long): Long {
        val buffer = ByteArray(SKIP_CHUNK_FRAMES * frameBytes)
        var left = frames * frameBytes
        while (left > 0) {
            val count = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (count < 0) break
            left -= count
        }
        return frames - left / frameBytes
    }

    override fun close() {
        runCatching { stream?.close() }
        stream = null
    }

    private fun readCurrent(dst: ByteArray, at: Int, count: Int): Int {
        if (pendingAt < pending.size) {
            val n = minOf(count, pending.size - pendingAt)
            System.arraycopy(pending, pendingAt, dst, at, n)
            pendingAt += n
            return n
        }
        return checkNotNull(stream).read(dst, at, count)
    }

    /** Opens the next part with audio in it; false when there is none left. */
    private fun nextPart(): Boolean {
        while (++index < parts.size) {
            close()
            val part = parts[index]
            val opened = part.open()
            stream = opened
            val head = readHead(opened, minOf(part.size, WavHeaderReader.PROBE_BYTES.toLong()).toInt())
            val info = WavHeaderReader.parse(ByteBuffer.wrap(head), part.size)
                ?: throw IOException("part ${index + 1} is not a readable WAV file")
            check(info, index)
            if (info.dataOffset > head.size) throw IOException("part ${index + 1} has its data beyond the probed header")
            pending = head
            pendingAt = info.dataOffset.toInt()
            remaining = info.availableDataBytes - info.availableDataBytes % info.frameBytes
            if (remaining > 0) return true
        }
        close()
        return false
    }

    /** InputStream.readNBytes needs API 33; minSdk is 31. */
    private fun readHead(input: InputStream, size: Int): ByteArray {
        val head = ByteArray(size)
        var filled = 0
        while (filled < size) {
            val count = input.read(head, filled, size - filled)
            if (count < 0) return head.copyOf(filled)
            filled += count
        }
        return head
    }

    private fun check(info: WavInfo, at: Int) {
        if (info.formatTag != SampleFormat.PCM_16.formatTag.toInt() || info.bitsPerSample != 16) {
            throw IOException("part ${at + 1} is ${info.formatLabel}, expected 16-bit PCM")
        }
        if (at == 0) {
            sampleRate = info.sampleRate
            fileChannels = info.channels
        } else if (info.sampleRate != sampleRate || info.channels != fileChannels) {
            throw IOException("part ${at + 1} is ${info.sampleRate} Hz x ${info.channels}, the take is $sampleRate Hz x $fileChannels")
        }
    }

    private companion object {
        const val BYTES_PER_SAMPLE = 2
        const val SKIP_CHUNK_FRAMES = 4096
    }
}
