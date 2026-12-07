package com.androidrecorder.capture.audio

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * One file a [WavWriter] writes to. [sourceChannel] null keeps every channel of the interleaved
 * block; an index writes that channel alone as a mono file. [label] names the file in failures.
 */
class WavOutput(val channel: FileChannel, val label: String, val sourceChannel: Int? = null)

/**
 * The file side of a [WavWriter] output: header, data position and de-interleaving.
 * Used only from the writer thread (or from the thread that closes a writer that never started).
 */
internal class WavTrack(
    private val output: WavOutput,
    private val sampleRate: Int,
    sourceChannels: Int,
    private val format: SampleFormat,
    maxDataBytes: Long,
) {
    val label: String get() = output.label
    private val channels = if (output.sourceChannel == null) sourceChannels else 1
    private val frameBytes = channels * format.bytesPerSample
    private val sourceFrameBytes = sourceChannels * format.bytesPerSample
    private val dataLimit: Long
    private var scratch: ByteBuffer? = null
    var dataBytes = 0L
        private set

    init {
        output.sourceChannel?.let { require(it in 0 until sourceChannels) { "sourceChannel $it out of range for $sourceChannels channels" } }
        require(maxDataBytes in frameBytes.toLong()..WavHeader.MAX_DATA_BYTES) { "maxDataBytes out of range: $maxDataBytes" }
        dataLimit = maxDataBytes / frameBytes * frameBytes
    }

    /** Bytes this track adds for an interleaved block of [sourceBytes]; a mono track drops a trailing partial frame. */
    private fun bytesFor(sourceBytes: Int): Int =
        if (output.sourceChannel == null) sourceBytes else sourceBytes / sourceFrameBytes * frameBytes

    fun hasRoom(sourceBytes: Int): Boolean = dataBytes + bytesFor(sourceBytes) <= dataLimit

    /** Throws [WavSizeLimitException] if [sourceBytes] of input would take this file past its limit. */
    fun checkRoom(sourceBytes: Int) {
        if (!hasRoom(sourceBytes)) throw WavSizeLimitException(dataLimit, label)
    }

    /** Appends the interleaved [block] (position to limit); does not move the block's position. */
    fun write(block: ByteBuffer) {
        val data = select(block)
        val count = data.remaining()
        var position = WavHeader.BYTES + dataBytes
        while (data.hasRemaining()) position += output.channel.write(data, position)
        dataBytes += count
    }

    /** Takes back the last [write] of [sourceBytes], so every file of a session ends on the same block. */
    fun undoWrite(sourceBytes: Int) {
        dataBytes -= bytesFor(sourceBytes)
        dropUndeclared()
    }

    /** Cuts bytes past the declared data (a block that failed half way). Best effort: the header is what readers trust. */
    fun dropUndeclared() {
        runCatching { output.channel.truncate(WavHeader.BYTES + dataBytes) }
    }

    fun writeHeader() {
        val header = WavHeader.build(dataBytes, sampleRate, channels, format)
        var position = 0L
        while (header.hasRemaining()) position += output.channel.write(header, position)
    }

    /** Final header and sync. The channel is closed by [close], also when this throws. */
    fun finish() {
        writeHeader()
        output.channel.force(true)
    }

    fun close() {
        runCatching { output.channel.close() }
    }

    private fun select(block: ByteBuffer): ByteBuffer {
        val source = output.sourceChannel ?: return block.duplicate()
        val bps = format.bytesPerSample
        val frames = block.remaining() / sourceFrameBytes
        val needed = frames * bps
        val out = scratch?.takeIf { it.capacity() >= needed }
            ?: ByteBuffer.allocate(needed).order(ByteOrder.LITTLE_ENDIAN).also { scratch = it }
        out.clear()
        var offset = block.position() + source * bps
        repeat(frames) {
            for (b in 0 until bps) out.put(block.get(offset + b))
            offset += sourceFrameBytes
        }
        out.flip()
        return out
    }
}

/** Closes every output's channel; used when a writer cannot be constructed. */
internal fun List<WavOutput>.closeAll() = forEach { runCatching { it.channel.close() } }

/** Wraps a failure so the message names the file it happened on. */
internal fun IOException.onFile(label: String): IOException =
    if (this is WavSizeLimitException) this else IOException("$label: ${message ?: javaClass.simpleName}", this)
