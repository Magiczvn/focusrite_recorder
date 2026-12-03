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

class WavSizeLimitException(limitBytes: Long, label: String? = null) :
    IOException(listOfNotNull(label, "WAV data limit of $limitBytes bytes reached").joinToString(": "))

/**
 * Writes interleaved audio in [format] from its own thread to one or more WAV files ([outputs]):
 * the whole interleaved stream, or a single channel as a mono file. Every file receives every block,
 * so all files of one writer always hold the same frames.
 *
 * Blocks travel in pooled buffers: at most [queueCapacity] are ever allocated, and once the pool
 * has warmed up [offer] allocates nothing. [offer] never blocks: when no buffer is free the block
 * is dropped and counted. The header is rewritten every [headerIntervalMs] with a positional
 * write, so a killed process leaves a file whose declared size is at most that far behind the
 * data. Owns every output channel and closes it, also when construction fails.
 *
 * Single producer: [offer] and [close] must be called from the same thread, or [close] only after
 * the producer has stopped. A block offered concurrently with [close] may be accepted and lost.
 */
class WavWriter(
    outputs: List<WavOutput>,
    sampleRate: Int,
    channels: Int,
    val format: SampleFormat = SampleFormat.FLOAT_32,
    private val queueCapacity: Int = 256,
    private val headerIntervalMs: Long = 2_000,
    maxDataBytes: Long = WavHeader.MAX_DATA_BYTES,
) : Closeable {
    /** A writer with a single file holding every channel. */
    constructor(
        channel: FileChannel,
        sampleRate: Int,
        channels: Int,
        format: SampleFormat = SampleFormat.FLOAT_32,
        queueCapacity: Int = 256,
        headerIntervalMs: Long = 2_000,
        maxDataBytes: Long = WavHeader.MAX_DATA_BYTES,
    ) : this(listOf(WavOutput(channel, "file")), sampleRate, channels, format, queueCapacity, headerIntervalMs, maxDataBytes)

    private val frameBytes = channels * format.bytesPerSample
    private val tracks: List<WavTrack>
    private val filled = ArrayBlockingQueue<ByteBuffer>(queueCapacity)
    private val free = ArrayBlockingQueue<ByteBuffer>(queueCapacity)
    private var allocated = 0
    private val dropped = AtomicLong()
    private val frames = AtomicLong()
    private val closing = AtomicBoolean(false)
    private var worker: Thread? = null
    private var inputBytes = 0L

    /** Set when writing stopped early (I/O error or size limit); names the file. Offers are rejected afterwards. */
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
            require(outputs.isNotEmpty()) { "at least one output is required" }
            tracks = outputs.map { WavTrack(it, sampleRate, channels, format, maxDataBytes) }
            writeHeaders()
        } catch (e: Exception) {
            outputs.closeAll()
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
                    writeHeaders()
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
            for (track in tracks) {
                try {
                    track.finish()
                } catch (e: IOException) {
                    if (failure == null) failure = e.onFile(track.label)
                } finally {
                    track.close()
                }
            }
        }
    }

    /** Checks every file has room first, so a size limit never leaves the files at different lengths. */
    private fun writeBlock(block: ByteBuffer) {
        val bytes = block.remaining()
        tracks.forEach { it.checkRoom(bytes) }
        tracks.forEach { track -> onTrack(track) { write(block) } }
        inputBytes += bytes
        frames.set(inputBytes / frameBytes)
        free.offer(block)
    }

    private fun writeHeaders() = tracks.forEach { track -> onTrack(track) { writeHeader() } }

    private inline fun onTrack(track: WavTrack, action: WavTrack.() -> Unit) {
        try {
            track.action()
        } catch (e: IOException) {
            throw e.onFile(track.label)
        }
    }

    private companion object {
        const val POLL_MS = 100L
        const val NANOS_PER_MS = 1_000_000L
    }
}
