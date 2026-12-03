package com.androidrecorder.capture.audio

import com.androidrecorder.capture.storage.RecordingStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.time.LocalDateTime

/** One writer feeding a stereo file and per-channel mono files ([OutputMode.SPLIT], [OutputMode.BOTH]). */
class WavWriterSplitTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun open(path: Path): FileChannel = FileChannel.open(path, CREATE, READ, WRITE, TRUNCATE_EXISTING)

    private fun wav(path: Path): ByteBuffer = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN)

    private fun pcm16(path: Path): ShortArray {
        val data = wav(path).apply { position(WavHeader.BYTES) }.asShortBuffer()
        return ShortArray(data.remaining()).also { data.get(it) }
    }

    private fun outputsFor(mode: OutputMode): Pair<List<Path>, List<WavOutput>> {
        val paths = mode.files.map { temp.newFile("${it.suffix ?: "stereo"}.wav").toPath() }
        val outputs = paths.zip(mode.files) { path, file -> WavOutput(open(path), path.fileName.toString(), file.sourceChannel) }
        return paths to outputs
    }

    @Test
    fun bothModeWritesStereoAndDeinterleavedMonoFilesOfEqualLength() {
        val (paths, outputs) = outputsFor(OutputMode.BOTH)
        val block = ShortArray(96)
        val left = ShortArray(48 * 40)
        val right = ShortArray(48 * 40)
        WavWriter(outputs, sampleRate = 48_000, channels = 2, format = SampleFormat.PCM_16, queueCapacity = 2).apply {
            start()
            var frame = 0
            repeat(40) {
                for (f in 0 until 48) {
                    // Ramp on ch1, the negated ramp minus one on ch2: a swap or offset cannot go unnoticed.
                    block[2 * f] = (frame - 1000).toShort()
                    block[2 * f + 1] = (999 - frame).toShort()
                    left[frame] = block[2 * f]
                    right[frame] = block[2 * f + 1]
                    frame++
                }
                while (!offer(block, block.size)) Thread.sleep(1)
            }
            close()
            assertNull(failure)
            assertEquals(48L * 40, framesWritten)
        }

        val stereo = pcm16(paths[0])
        assertArrayEquals(left, ShortArray(left.size) { stereo[2 * it] })
        assertArrayEquals(right, ShortArray(right.size) { stereo[2 * it + 1] })
        assertArrayEquals(left, pcm16(paths[1]))
        assertArrayEquals(right, pcm16(paths[2]))

        val mono = wav(paths[1])
        assertEquals(1, mono.getShort(22).toInt())
        assertEquals(48_000 * 2, mono.getInt(28))
        assertEquals(2, mono.getShort(32).toInt())
        assertEquals(16, mono.getShort(34).toInt())
        assertEquals(left.size * 2, mono.getInt(40))
        assertEquals(stereo.size * 2, wav(paths[0]).getInt(40))
    }

    @Test
    fun splitFloatFilesAreMonoFloat() {
        val (paths, outputs) = outputsFor(OutputMode.SPLIT)
        WavWriter(outputs, sampleRate = 44_100, channels = 2).apply {
            offer(floatArrayOf(0.25f, -0.5f, 1f, -1f), 4)
            close()
        }
        val mic = wav(paths[0])
        assertEquals(3, mic.getShort(20).toInt())
        assertEquals(1, mic.getShort(22).toInt())
        assertEquals(0.25f, mic.getFloat(44), 0f)
        assertEquals(1f, mic.getFloat(48), 0f)
        assertEquals(-0.5f, wav(paths[1]).getFloat(44), 0f)
        assertEquals(-1f, wav(paths[1]).getFloat(48), 0f)
    }

    @Test
    fun sizeLimitStopsEveryFileAtTheSameFrameAndNamesTheFile() {
        val (paths, outputs) = outputsFor(OutputMode.BOTH)
        // 64 data bytes: the stereo file (4 bytes per frame) fills after 16 frames, the mono files would take 32.
        val writer = WavWriter(outputs, sampleRate = 48_000, channels = 2, format = SampleFormat.PCM_16, maxDataBytes = 64)
        writer.offer(ShortArray(24), 24)
        writer.offer(ShortArray(24), 24)
        writer.close()

        assertTrue(writer.failure is WavSizeLimitException)
        assertTrue(writer.failure!!.message!!.startsWith("stereo.wav: "))
        assertEquals(12L, writer.framesWritten)
        assertEquals(listOf(48, 24, 24), paths.map { wav(it).getInt(40) })
    }

    @Test
    fun ioFailureNamesTheFileItHappenedOn() {
        val (_, outputs) = outputsFor(OutputMode.SPLIT)
        val writer = WavWriter(outputs, sampleRate = 48_000, channels = 2, format = SampleFormat.PCM_16)
        outputs[1].channel.close()
        writer.offer(ShortArray(8), 8)
        writer.close()
        assertTrue(writer.failure!!.message!!.startsWith("mic.wav: "))
    }

    @Test
    fun invalidOutputClosesEveryChannel() {
        val (_, outputs) = outputsFor(OutputMode.SPLIT)
        val bad = outputs + WavOutput(open(temp.newFile("bad.wav").toPath()), "bad", sourceChannel = 2)
        assertThrows(IllegalArgumentException::class.java) { WavWriter(bad, sampleRate = 48_000, channels = 2) }
        bad.forEach { assertFalse(it.channel.isOpen) }
    }

    @Test
    fun sessionFilesShareTheSessionName() {
        val session = RecordingStore.sessionName(LocalDateTime.of(2026, 12, 3, 12, 5, 9))
        assertEquals("261203-120509", session)
        assertEquals(
            listOf(
                "261203-120509.wav",
                "261203-120509-inst.wav",
                "261203-120509-mic.wav",
            ),
            OutputMode.BOTH.files.map { RecordingStore.fileName(session, null, it.suffix) },
        )
        assertEquals("$session-part02-mic.wav", RecordingStore.fileName(session, 2, "mic"))
        assertEquals("$session-part01.wav", RecordingStore.fileName(session, 1, null))
        // Scarlett Solo 4th Gen: USB channel 1 is Input 1 (Inst), channel 2 is Input 2 (Mic).
        assertEquals(listOf("inst" to 0, "mic" to 1), OutputMode.SPLIT.files.map { it.suffix to it.sourceChannel })
    }
}
