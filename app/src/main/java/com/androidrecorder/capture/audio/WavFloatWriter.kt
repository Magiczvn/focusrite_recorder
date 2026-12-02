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
 * Writes interleaved float32 audio to a WAV file from its own thread.
 *
 * [offer] never blocks: when the queue is full the block is dropped and counted. The header is
 * rewritten every [headerIntervalMs] with a positional write, so a killed process leaves a file
 * whose declared size is at most that far behind the data. Owns [channel] and closes it, also
 * when construction fails.
 *
 * Single producer: [offer] and [close] must be called from the same thread, or [close] only after
 * the producer has stopped. A block offered concurrently with [close] may be accepted and lost.
 */
class WavFloatWriter(
    private val channel: FileChannel,
    private val sampleRate: Int,
    private val channels: Int,
    queueCapacity: Int = 256,
    private val headerIntervalMs: Long = 2_000,
    maxDataBytes: Long = MAX_WAV_DATA_BYTES,
) : Closeable {
    private val frameBytes = channels * BYTES_PER_SAMPLE
    private var dataLimit = 0L
    private val queue = ArrayBlockingQueue<FloatArray>(queueCapacity)
    private val dropped = AtomicLong()
    private val frames = AtomicLong()
    private val closing = AtomicBoolean(false)
    private var worker: Thread? = null
    private var dataBytes = 0L
    private var buffer = ByteBuffer.allocateDirect(0)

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
            require(maxDataBytes in frameBytes.toLong()..MAX_WAV_DATA_BYTES) { "maxDataBytes out of range: $maxDataBytes" }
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

    /** Copies [count] samples and queues them. Returns false if the block was dropped or rejected. */
    fun offer(samples: FloatArray, count: Int): Boolean {
        if (closing.get() || failure != null) return false
        if (queue.offer(samples.copyOf(count))) return true
        dropped.incrementAndGet()
        return false
    }

    /** Writes everything still queued, finalises the header and closes the channel. */
    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        worker?.join() ?: drain()
    }

    private fun drain() {
        var lastHeaderNanos = System.nanoTime()
        try {
            while (true) {
                val block = queue.poll(POLL_MS, TimeUnit.MILLISECONDS)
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
            while (true) writeBlock(queue.poll() ?: break)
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

    private fun writeBlock(block: FloatArray) {
        val bytes = block.size * BYTES_PER_SAMPLE
        if (dataBytes + bytes > dataLimit) throw WavSizeLimitException(dataLimit)
        if (buffer.capacity() < bytes) buffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.clear()
        buffer.asFloatBuffer().put(block)
        buffer.limit(bytes)
        var position = HEADER_BYTES + dataBytes
        while (buffer.hasRemaining()) position += channel.write(buffer, position)
        dataBytes += bytes
        frames.set(dataBytes / frameBytes)
    }

    private fun writeHeader() {
        val header = buildHeader(dataBytes, sampleRate, channels)
        var position = 0L
        while (header.hasRemaining()) position += channel.write(header, position)
    }

    companion object {
        const val HEADER_BYTES = 44
        const val BYTES_PER_SAMPLE = 4

        /** RIFF sizes are unsigned 32-bit; the RIFF size field also counts 36 header bytes. */
        const val MAX_WAV_DATA_BYTES = 0xFFFF_FFFFL - (HEADER_BYTES - 8)

        /** The 44-byte header for [dataBytes] of float32 audio. Size fields are unsigned 32-bit. */
        internal fun buildHeader(dataBytes: Long, sampleRate: Int, channels: Int): ByteBuffer {
            require(dataBytes in 0..MAX_WAV_DATA_BYTES) { "dataBytes out of range: $dataBytes" }
            val frameBytes = channels * BYTES_PER_SAMPLE
            return ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
                put(RIFF)
                putInt((HEADER_BYTES - 8 + dataBytes).toInt())
                put(WAVE)
                put(FMT)
                putInt(FMT_CHUNK_BYTES)
                putShort(FORMAT_IEEE_FLOAT)
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(sampleRate * frameBytes)
                putShort(frameBytes.toShort())
                putShort((BYTES_PER_SAMPLE * 8).toShort())
                put(DATA)
                putInt(dataBytes.toInt())
                flip()
            }
        }

        private const val FMT_CHUNK_BYTES = 16
        private const val FORMAT_IEEE_FLOAT: Short = 3
        private const val POLL_MS = 100L
        private const val NANOS_PER_MS = 1_000_000L
        private val RIFF = "RIFF".toByteArray(Charsets.US_ASCII)
        private val WAVE = "WAVE".toByteArray(Charsets.US_ASCII)
        private val FMT = "fmt ".toByteArray(Charsets.US_ASCII)
        private val DATA = "data".toByteArray(Charsets.US_ASCII)
    }
}
