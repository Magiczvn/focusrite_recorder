package com.androidrecorder.capture.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE

/** Parts: a capture continues in new files without losing or repeating a frame. */
class WavWriterRotationTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val opened = mutableListOf<Path>()

    private fun output(name: String, sourceChannel: Int? = null): WavOutput {
        val path = temp.root.toPath().resolve(name)
        opened.add(path)
        return WavOutput(FileChannel.open(path, CREATE, READ, WRITE, TRUNCATE_EXISTING), name, sourceChannel)
    }

    private fun wav(path: Path): ByteBuffer = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN)

    private fun pcm16(path: Path): ShortArray {
        val data = wav(path).apply { position(WavHeader.BYTES) }.asShortBuffer()
        return ShortArray(data.remaining()).also { data.get(it) }
    }

    private fun writer(rotation: Rotation?, maxDataBytes: Long = WavHeader.MAX_DATA_BYTES, first: List<WavOutput> = listOf(output("p1.wav"))) =
        WavWriter(first, sampleRate = 48_000, channels = 2, format = SampleFormat.PCM_16, queueCapacity = 16, maxDataBytes = maxDataBytes, rotation = rotation)

    /** Offers [blocks] blocks of [frames] stereo frames, ch1 a running ramp and ch2 its negation. */
    private fun WavWriter.feed(blocks: Int, frames: Int): ShortArray {
        val all = ShortArray(blocks * frames * 2)
        val block = ShortArray(frames * 2)
        var next = 0
        repeat(blocks) {
            for (f in 0 until frames) {
                val v = (next / 2).toShort()
                block[2 * f] = v
                block[2 * f + 1] = (-v - 1).toShort()
                all[next++] = block[2 * f]
                all[next++] = block[2 * f + 1]
            }
            while (!offer(block, block.size)) Thread.sleep(1)
        }
        return all
    }

    @Test
    fun timedPartsAreContiguousAndSwitchAtBlockBoundaries() {
        // 10-frame parts, 4-frame blocks: a part takes two blocks (8 frames); a third would pass 10.
        val writer = writer(Rotation(partFrames = 10) { part -> listOf(output("p$part.wav")) })
        writer.start()
        val expected = writer.feed(blocks = 5, frames = 4)
        writer.close()

        assertNull(writer.failure)
        assertEquals(20L, writer.framesWritten)
        assertEquals(listOf("p1.wav", "p2.wav", "p3.wav"), opened.map { it.fileName.toString() })
        assertEquals(listOf(32, 32, 16), opened.map { wav(it).getInt(40) })
        assertArrayEquals(expected, opened.flatMap { pcm16(it).toList() }.toShortArray())
    }

    @Test
    fun splitFilesRotateTogether() {
        val first = listOf(output("p1-mic.wav", 0), output("p1-inst.wav", 1))
        val writer = writer(Rotation(partFrames = 8) { part -> listOf(output("p$part-mic.wav", 0), output("p$part-inst.wav", 1)) }, first = first)
        val expected = writer.feed(blocks = 3, frames = 4)
        writer.close()

        assertNull(writer.failure)
        assertEquals(listOf("p1-mic.wav", "p1-inst.wav", "p2-mic.wav", "p2-inst.wav"), opened.map { it.fileName.toString() })
        val mic = pcm16(opened[0]).toList() + pcm16(opened[2]).toList()
        val inst = pcm16(opened[1]).toList() + pcm16(opened[3]).toList()
        assertEquals(expected.filterIndexed { i, _ -> i % 2 == 0 }, mic)
        assertEquals(expected.filterIndexed { i, _ -> i % 2 == 1 }, inst)
    }

    @Test
    fun sizeLimitRotatesInsteadOfStopping() {
        // 40 data bytes is 10 stereo frames; 4-frame blocks (16 bytes) fit twice per file.
        val writer = writer(Rotation(partFrames = null) { part -> listOf(output("p$part.wav")) }, maxDataBytes = 40)
        val expected = writer.feed(blocks = 5, frames = 4)
        writer.close()

        assertNull(writer.failure)
        assertEquals(listOf(32, 32, 16), opened.map { wav(it).getInt(40) })
        assertArrayEquals(expected, opened.flatMap { pcm16(it).toList() }.toShortArray())
    }

    @Test
    fun failedOpenStopsTheCaptureAndLeavesThePreviousPartFinal() {
        val writer = writer(Rotation(partFrames = 4) { throw IOException("MediaStore refused") })
        writer.feed(blocks = 3, frames = 4)
        writer.close()

        val failure = writer.failure
        assertTrue(failure?.message, failure!!.message!!.startsWith("could not open part 2: MediaStore refused"))
        assertEquals(4L, writer.framesWritten)
        assertEquals(16, wav(opened[0]).getInt(40))
        assertEquals(WavHeader.BYTES + 16L, Files.size(opened[0]))
    }

    @Test
    fun aBlockLargerThanAnEmptyFileStillFailsInsteadOfRotatingForever() {
        val writer = writer(Rotation(partFrames = null) { part -> listOf(output("p$part.wav")) }, maxDataBytes = 8)
        writer.offer(ShortArray(8), 8)
        writer.close()

        assertTrue(writer.failure is WavSizeLimitException)
        assertEquals(1, opened.size)
    }
}
