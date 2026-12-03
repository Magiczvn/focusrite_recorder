package com.androidrecorder.capture.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE

/** 16-bit PCM output and buffer pooling of [WavWriter]. */
class WavWriterPcm16Test {
    @get:Rule
    val temp = TemporaryFolder()

    private fun newWriter(path: Path, queueCapacity: Int = 256) = WavWriter(
        FileChannel.open(path, CREATE, READ, WRITE, TRUNCATE_EXISTING),
        sampleRate = 48_000,
        channels = 2,
        format = SampleFormat.PCM_16,
        queueCapacity = queueCapacity,
    )

    private fun bytes(path: Path): ByteBuffer = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN)

    @Test
    fun headerDescribesPcm16StereoFile() {
        val path = temp.newFile("pcm16.wav").toPath()
        newWriter(path).apply {
            start()
            offer(ShortArray(200), 200)
            close()
            assertNull(failure)
            assertEquals(100L, framesWritten)
        }

        val h = bytes(path)
        assertEquals(44 + 400, h.capacity())
        assertEquals(1, h.getShort(20).toInt())
        assertEquals(2, h.getShort(22).toInt())
        assertEquals(48_000 * 4, h.getInt(28))
        assertEquals(4, h.getShort(32).toInt())
        assertEquals(16, h.getShort(34).toInt())
        assertEquals(400, h.getInt(40))
        assertEquals(36 + 400, h.getInt(4))
    }

    @Test
    fun samplesAreWrittenBitExactAcrossPooledBuffers() {
        val path = temp.newFile("exact.wav").toPath()
        val block = ShortArray(64)
        val expected = ShortArray(64 * 50)
        // Two pooled buffers for 50 blocks: buffers are reused, and the content must never mix up.
        newWriter(path, queueCapacity = 2).apply {
            start()
            var next = 0
            for (b in 0 until 50) {
                for (i in block.indices) block[i] = (b * 64 + i - 1600).toShort()
                while (!offer(block, block.size)) Thread.sleep(1)
                block.copyInto(expected, next)
                next += block.size
            }
            close()
            assertNull(failure)
        }

        val data = bytes(path).apply { position(44) }.asShortBuffer()
        val read = ShortArray(data.remaining()).also { data.get(it) }
        assertArrayEquals(expected, read)
    }

    @Test
    fun extremesSurviveUnchanged() {
        val path = temp.newFile("extremes.wav").toPath()
        val samples = shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE, 0, -1)
        newWriter(path).apply {
            start()
            offer(samples, samples.size)
            close()
        }
        val data = bytes(path).apply { position(44) }.asShortBuffer()
        assertArrayEquals(samples, ShortArray(4).also { data.get(it) })
    }

    @Test
    fun exhaustedPoolDropsAndCounts() {
        val writer = newWriter(temp.newFile("drops.wav").toPath(), queueCapacity = 2)
        val accepted = (1..5).count { writer.offer(ShortArray(8), 8) }
        assertEquals(2, accepted)
        assertEquals(3L, writer.droppedBlocks)
        writer.close()
        assertEquals(8L, writer.framesWritten)
    }

    @Test(expected = IllegalStateException::class)
    fun floatSamplesAreRejectedByAPcm16Writer() {
        val writer = newWriter(temp.newFile("mismatch.wav").toPath())
        try {
            assertFalse(writer.offer(FloatArray(4), 4))
        } finally {
            writer.close()
        }
    }

    @Test
    fun meterScales16BitLikeThePlatformAndFlagsBothRails() {
        val meter = LevelMeter(2)
        meter.process(shortArrayOf(Short.MAX_VALUE, -16_384, Short.MIN_VALUE, 100), 4)
        val snap = meter.snapshot()
        assertEquals(1f, snap.peaks[0], 0f)
        assertEquals(0.5f, snap.peaks[1], 0f)
        assertEquals(listOf(2L, 0L), snap.clipCounts)
    }
}
