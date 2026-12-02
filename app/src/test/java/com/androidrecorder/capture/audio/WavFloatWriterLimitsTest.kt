package com.androidrecorder.capture.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE

/** Size limits near 4 GB and failure paths of [WavFloatWriter]. */
class WavFloatWriterLimitsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun newPath(): Path = temp.newFile("capture.wav").toPath()

    private fun open(path: Path): FileChannel = FileChannel.open(path, READ, WRITE)

    private fun declaredDataBytes(path: Path): Int =
        ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN).getInt(40)

    private fun awaitFailure(writer: WavFloatWriter) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (writer.failure == null && System.nanoTime() < deadline) Thread.sleep(5)
        assertNotNull("writer did not report a failure", writer.failure)
    }

    @Test
    fun sizeFieldsAreUnsignedAboveTwoGigabytes() {
        val dataBytes = 3_000_000_000L
        val header = WavFloatWriter.buildHeader(dataBytes, sampleRate = 192_000, channels = 2)

        assertEquals(dataBytes + 36, header.getInt(4).toLong() and 0xFFFF_FFFFL)
        assertEquals(dataBytes, header.getInt(40).toLong() and 0xFFFF_FFFFL)
        assertEquals(192_000 * 8, header.getInt(28))
    }

    @Test
    fun largestAllowedFileFillsTheRiffSizeFieldExactly() {
        val header = WavFloatWriter.buildHeader(WavFloatWriter.MAX_WAV_DATA_BYTES, sampleRate = 48_000, channels = 2)

        assertEquals(0xFFFF_FFFFL, header.getInt(4).toLong() and 0xFFFF_FFFFL)
        assertThrows(IllegalArgumentException::class.java) {
            WavFloatWriter.buildHeader(WavFloatWriter.MAX_WAV_DATA_BYTES + 1, sampleRate = 48_000, channels = 2)
        }
    }

    @Test
    fun limitIsRoundedDownToAWholeFrame() {
        val path = newPath()
        // 87 bytes rounds down to 80 (10 stereo frames); 84 bytes would fit an unrounded limit.
        val writer = WavFloatWriter(open(path), sampleRate = 48_000, channels = 2, maxDataBytes = 87)
        writer.offer(FloatArray(20), 20)
        writer.offer(FloatArray(1), 1)
        writer.close()

        assertTrue(writer.failure is WavSizeLimitException)
        assertEquals(80, declaredDataBytes(path))
    }

    @Test
    fun runningWriterRejectsOffersAfterReachingTheLimit() {
        val path = newPath()
        val writer = WavFloatWriter(open(path), sampleRate = 48_000, channels = 2, maxDataBytes = 64)
        writer.start()
        writer.offer(FloatArray(16), 16)
        writer.offer(FloatArray(16), 16)
        awaitFailure(writer)

        assertFalse(writer.offer(FloatArray(16), 16))
        assertEquals(0L, writer.droppedBlocks)
        writer.close()
        assertEquals(64, declaredDataBytes(path))
        assertEquals(8L, writer.framesWritten)
    }

    @Test
    fun ioFailureIsReportedAndCloseStillReturns() {
        val channel = open(newPath())
        val writer = WavFloatWriter(channel, sampleRate = 48_000, channels = 2)
        writer.start()
        channel.close()
        writer.offer(FloatArray(16), 16)
        awaitFailure(writer)

        assertFalse(writer.offer(FloatArray(16), 16))
        writer.close()
        writer.close()
        assertEquals(0L, writer.framesWritten)
    }

    @Test
    fun invalidArgumentsCloseTheChannelTheWriterWasGiven() {
        val channel = open(newPath())

        assertThrows(IllegalArgumentException::class.java) {
            WavFloatWriter(channel, sampleRate = 0, channels = 2)
        }
        assertFalse(channel.isOpen)
    }
}
