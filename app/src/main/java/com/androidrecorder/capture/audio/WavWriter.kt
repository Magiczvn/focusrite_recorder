package com.androidrecorder.capture.audio

import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class WavSizeLimitException(limitBytes: Long) : IOException("WAV data limit of $limitBytes bytes reached")

/**
 * Writes interleaved audio in [format] to a WAV file from its own thread.
 *
 * Blocks travel in pooled buffers: at most [queueCapacity] are ever allocated, and once the pool
 * has warmed up [offer] allocates nothing. [offer] never blocks: when no buffer is free the block
 * is dropped and counted. The header is rewritten every [headerIntervalMs] with a positional
 * write, so a killed process leaves a file whose declared size is at most that far behind the
 * data. Owns [channel] and closes it, also when construction fails.
 *
 * Single producer: [offer] and [close] must be called from the same thread, or [close] only after
 * the producer has stopped. A block offered concurrently with [close] may be accepted and lost.
 */
class WavWriter(
    private val channel: FileChannel,
    private val sampleRate: Int,
    private val channels: Int,
    val format: SampleFormat = SampleFormat.FLOAT_32,
    private val queueCapacity: Int = 256,
    private val headerIntervalMs: Long = 2_000,
    maxDataBytes: Long = WavHeader.MAX_DATA_BYTES,
) : Closeable {
    private val frameBytes = channels * format.bytesPerSample
    private var dataLimit = 0L
    private val filled = ArrayBlockingQueue<ByteBuffer>(queueCapacity)
    private val free = ArrayBlockingQueue<ByteBuffer>(queueCapacity)
    private var allocated = 0
    private val dropped = AtomicLong()
    private val frames = AtomicLong()
    private val closing = AtomicBoolean(false)
    private var worker: Thread? = null
    private var dataBytes = 0L

    /** Set when writing stopped early (I/O error or size limit). Offers are rejected afterwards. */
    @Volatile
    var failure: IOException? = null
        private set

    val droppedBlocks: Long get() = dropped.get()
    val framesWritten: Long get() = frames.get()

    init {
        try {
            require(sampleRate > 0) { "sampleRate must be positive, was $sampleRate" }
            require(channels > 0) { "channels must be positive, was $channels" }
            require(queueCapacity > 0) { "queueCapacity must be positive, was $queueCapacity" }
            require(maxDataBytes in frameBytes.toLong()..WavHeader.MAX_DATA_BYTES) { "maxDataBytes out of range: $maxDataBytes" }
            dataLimit = maxDataBytes / frameBytes * frameBytes
            writeHeader()
        } catch (e: Exception) {
            runCatching { channel.close() }
            throw e
        }
    }

    fun start() {
        check(worker == null) { "writer already started" }
        worker = thread(name = "wav-writer") { drain() }
    }

    /** Queues [count] float samples. Returns false if the block was dropped or rejected. */
    fun offer(samples: FloatArray, count: Int): Boolean {
        check(format == SampleFormat.FLOAT_32) { "writer expects $format samples" }
        val block = acquire(count * Float.SIZE_BYTES) ?: return false
        for (i in 0 until count) block.putFloat(i * Float.SIZE_BYTES, samples[i])
        return submit(block, count * Float.SIZE_BYTES)
    }

    /** Queues [count] 16-bit samples. Returns false if the block was dropped or rejected. */
    fun offer(samples: ShortArray, count: Int): Boolean {
        check(format == SampleFormat.PCM_16) { "writer expects $format samples" }
        val block = acquire(count * Short.SIZE_BYTES) ?: return false
        for (i in 0 until count) block.putShort(i * Short.SIZE_BYTES, samples[i])
        return submit(block, count * Short.SIZE_BYTES)
    }

    /** Writes everything still queued, finalises the header and closes the channel. */
    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        worker?.join() ?: drain()
    }

    /** A free pooled buffer of at least [bytes], or null (counted as a drop) when the pool is exhausted. */
    private fun acquire(bytes: Int): ByteBuffer? {
        if (closing.get() || failure != null) return null
        var block = free.poll()
        if (block == null && allocated < queueCapacity) {
            allocated++
            block = newBlock(bytes)
        }
        if (block == null) {
            dropped.incrementAndGet()
            return null
        }
        // A larger block than before (not expected with a fixed read size) replaces the buffer once.
        return if (block.capacity() < bytes) newBlock(bytes) else block
    }

    private fun submit(block: ByteBuffer, bytes: Int): Boolean {
        block.clear().limit(bytes)
        // Never fails: at most queueCapacity buffers exist, so `filled` always has room.
        return filled.offer(block)
    }

    private fun newBlock(bytes: Int): ByteBuffer = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun drain() {
        var lastHeaderNanos = System.nanoTime()
        try {
            while (true) {
                val block = filled.poll(POLL_MS, TimeUnit.MILLISECONDS)
                if (block == null) {
                    if (closing.get()) break else continue
                }
                writeBlock(block)
                val now = System.nanoTime()
                if (now - lastHeaderNanos >= headerIntervalMs * NANOS_PER_MS) {
                    writeHeader()
                    lastHeaderNanos = now
                }
            }
            // Anything queued between the last poll and close() being observed.
            while (true) writeBlock(filled.poll() ?: break)
        } catch (e: IOException) {
            failure = e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            failure = IOException("writer interrupted", e)
        } catch (e: Exception) {
            failure = IOException("writer failed: ${e.javaClass.simpleName}", e)
        } finally {
            try {
                writeHeader()
                channel.force(true)
            } catch (e: IOException) {
                if (failure == null) failure = e
            }
            runCatching { channel.close() }
        }
    }

    private fun writeBlock(block: ByteBuffer) {
        val bytes = block.remaining()
        if (dataBytes + bytes > dataLimit) throw WavSizeLimitException(dataLimit)
        var position = WavHeader.BYTES + dataBytes
        while (block.hasRemaining()) position += channel.write(block, position)
        dataBytes += bytes
        frames.set(dataBytes / frameBytes)
        free.offer(block)
    }

    private fun writeHeader() {
        val header = WavHeader.build(dataBytes, sampleRate, channels, format)
        var position = 0L
        while (header.hasRemaining()) position += channel.write(header, position)
    }

    private companion object {
        const val POLL_MS = 100L
        const val NANOS_PER_MS = 1_000_000L
    }
}
