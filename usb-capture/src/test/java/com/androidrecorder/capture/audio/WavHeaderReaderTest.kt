package com.androidrecorder.capture.audio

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
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE

class WavHeaderReaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun parse(path: Path, sizeOverride: Long? = null): WavInfo? {
        val bytes = Files.readAllBytes(path)
        val head = ByteBuffer.wrap(bytes, 0, minOf(bytes.size, WavHeaderReader.PROBE_BYTES)).slice()
        return WavHeaderReader.parse(head, sizeOverride ?: bytes.size.toLong())
    }

    private fun written(format: SampleFormat, frames: Int): Path {
        val path = temp.newFile().toPath()
        WavWriter(FileChannel.open(path, CREATE, READ, WRITE, TRUNCATE_EXISTING), 48_000, 2, format).apply {
            if (format == SampleFormat.PCM_16) offer(ShortArray(frames * 2), frames * 2) else offer(FloatArray(frames * 2), frames * 2)
            close()
        }
        return path
    }

    @Test
    fun readsAFinalPcm16FileFromTheWriter() {
        val info = parse(written(SampleFormat.PCM_16, 48_000))!!
        assertEquals(1, info.formatTag)
        assertEquals(2, info.channels)
        assertEquals(48_000, info.sampleRate)
        assertEquals(16, info.bitsPerSample)
        assertEquals(44L, info.dataOffset)
        assertEquals(48_000L, info.frames)
        assertEquals(1_000L, info.durationMs)
        assertTrue(info.isComplete)
        assertEquals("16-bit PCM", info.formatLabel)
    }

    @Test
    fun readsAFloatFile() {
        val info = parse(written(SampleFormat.FLOAT_32, 4_800))!!
        assertEquals(3, info.formatTag)
        assertEquals(100L, info.durationMs)
        assertEquals("32-bit float", info.formatLabel)
    }

    @Test
    fun aHeaderBehindTheDataIsIncompleteButKeepsTheDataLength() {
        // What a killed process leaves: data written after the last periodic header rewrite.
        val path = written(SampleFormat.PCM_16, 48_000)
        val stale = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0, 96_000)
        FileChannel.open(path, WRITE).use { it.write(stale, 40) }
        val info = parse(path)!!
        assertFalse(info.isComplete)
        assertEquals(96_000L, info.declaredDataBytes)
        assertEquals(48_000L, info.frames)
    }

    @Test
    fun aTruncatedFileIsIncompleteAndPlaysOnlyWhatIsThere() {
        val info = parse(written(SampleFormat.PCM_16, 48_000), sizeOverride = 44L + 1_000)!!
        assertFalse(info.isComplete)
        assertEquals(250L, info.frames)
    }

    @Test
    fun skipsUnknownChunksBeforeData() {
        val list = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN).put("LIST".toByteArray()).putInt(1).put(0).put(0)
        val canonical = WavHeader.build(8, 44_100, 1, SampleFormat.PCM_16)
        val head = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        head.put(canonical.array(), 0, 36).put(list.array()).put(canonical.array(), 36, 8).flip()
        val info = WavHeaderReader.parse(head, 54L + 8)!!
        assertEquals(54L, info.dataOffset)
        assertEquals(44_100, info.sampleRate)
        assertTrue(info.isComplete)
    }

    @Test
    fun rejectsWhatIsNotAWav() {
        assertNull(WavHeaderReader.parse(ByteBuffer.wrap("ID3\u0004 not a wav file at all, padded....".toByteArray()), 100))
        assertNull(WavHeaderReader.parse(ByteBuffer.allocate(4), 4))
        val noFmt = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(12).put("WAVE".toByteArray()).put("data".toByteArray()).putInt(0)
        noFmt.flip()
        assertNull(WavHeaderReader.parse(noFmt, 20))
    }
}
