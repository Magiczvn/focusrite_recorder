package com.androidrecorder.capture.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import kotlin.math.PI
import kotlin.math.sin

class WavFloatWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun open(path: Path): FileChannel = FileChannel.open(path, CREATE, READ, WRITE, TRUNCATE_EXISTING)

    private fun newPath(): Path = temp.newFile("capture.wav").toPath()

    private fun header(path: Path): ByteBuffer = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN)

    private fun tag(buffer: ByteBuffer, offset: Int): String = String(ByteArray(4) { buffer.get(offset + it) }, Charsets.US_ASCII)

    @Test
    fun headerDescribesFloatStereoFile() {
        val path = newPath()
        WavFloatWriter(open(path), sampleRate = 48_000, channels = 2).apply {
            start()
            assertTrue(offer(FloatArray(200), 200))
            close()
            assertNull(failure)
            assertEquals(100L, framesWritten)
        }

        val h = header(path)
        assertEquals(44 + 800, h.capacity())
        assertEquals("RIFF", tag(h, 0))
        assertEquals(36 + 800, h.getInt(4))
        assertEquals("WAVE", tag(h, 8))
        assertEquals("fmt ", tag(h, 12))
        assertEquals(16, h.getInt(16))
        assertEquals(3, h.getShort(20).toInt())
        assertEquals(2, h.getShort(22).toInt())
        assertEquals(48_000, h.getInt(24))
        assertEquals(48_000 * 8, h.getInt(28))
        assertEquals(8, h.getShort(32).toInt())
        assertEquals(32, h.getShort(34).toInt())
        assertEquals("data", tag(h, 36))
        assertEquals(800, h.getInt(40))
    }

    @Test
    fun samplesRoundTripInOrderAcrossBlocks() {
        val path = newPath()
        val first = floatArrayOf(0.25f, -0.5f, 1.0f, -1.0f)
        val second = floatArrayOf(0.125f, 0f, 99f, 99f)
        WavFloatWriter(open(path), sampleRate = 44_100, channels = 2).apply {
            start()
            offer(first, first.size)
            offer(second, 2)
            close()
        }

        val data = header(path).apply { position(44) }.asFloatBuffer()
        val read = FloatArray(data.remaining()).also { data.get(it) }
        assertArrayEquals(floatArrayOf(0.25f, -0.5f, 1.0f, -1.0f, 0.125f, 0f), read, 0f)
    }

    @Test
    fun headerIsValidBeforeCloseSoAKilledProcessLeavesAReadableFile() {
        val path = newPath()
        val writer = WavFloatWriter(open(path), sampleRate = 48_000, channels = 2, headerIntervalMs = 0)
        writer.start()
        repeat(3) { writer.offer(FloatArray(64), 64) }
        try {
            val deadline = System.nanoTime() + 5_000_000_000L
            var declared = 0
            while (declared != 768 && System.nanoTime() < deadline) {
                declared = header(path).getInt(40)
                Thread.sleep(10)
            }
            assertEquals(768, declared)
            assertEquals(36 + 768, header(path).getInt(4))
        } finally {
            writer.close()
        }
    }

    @Test
    fun fullQueueDropsAndCountsBlocksWithoutBlocking() {
        val path = newPath()
        val writer = WavFloatWriter(open(path), sampleRate = 48_000, channels = 2, queueCapacity = 2)
        // Not started yet, so nothing drains the queue: this is a stalled writer.
        val accepted = (1..5).count { writer.offer(FloatArray(8), 8) }
        assertEquals(2, accepted)
        assertEquals(3L, writer.droppedBlocks)

        writer.close()
        assertEquals(8L, writer.framesWritten)
        assertEquals(64, header(path).getInt(40))
    }

    @Test
    fun sizeLimitStopsWritingAndLeavesAConsistentHeader() {
        val path = newPath()
        val writer = WavFloatWriter(open(path), sampleRate = 48_000, channels = 2, maxDataBytes = 80)
        writer.offer(FloatArray(16), 16)
        writer.offer(FloatArray(16), 16)
        writer.close()

        assertTrue(writer.failure is WavSizeLimitException)
        assertEquals(64, header(path).getInt(40))
        assertEquals(44 + 64, Files.size(path).toInt())
    }

    @Test
    fun offersAfterCloseAreRejectedAndNotCountedAsDrops() {
        val writer = WavFloatWriter(open(newPath()), sampleRate = 48_000, channels = 1)
        writer.start()
        writer.close()
        assertFalse(writer.offer(FloatArray(4), 4))
        assertEquals(0L, writer.droppedBlocks)
        writer.close()
    }

    /**
     * Leaves one second of a 1 kHz tone at -6.02 dBFS (ch1) with a silent ch2 in the system temp
     * directory so scripts/analyze-wav.py and ffmpeg can cross-check the writer's output.
     */
    @Test
    fun writesSampleFileForExternalAnalysis() {
        val path = Paths.get(System.getProperty("java.io.tmpdir"), "usb-capture-harness-sample.wav")
        val rate = 48_000
        val block = FloatArray(960)
        WavFloatWriter(open(path), sampleRate = rate, channels = 2).apply {
            start()
            var frame = 0
            repeat(rate / (block.size / 2)) {
                for (i in block.indices step 2) {
                    block[i] = (0.5 * sin(2 * PI * 1_000 * frame++ / rate)).toFloat()
                    block[i + 1] = 0f
                }
                while (!offer(block, block.size)) Thread.sleep(1)
            }
            close()
            assertNull(failure)
            assertEquals(rate.toLong(), framesWritten)
        }
    }
}
