package com.androidrecorder.capture.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE

/** After a write or rotation failure the files of one session still agree with each other. */
class WavPartsFailureTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val block = ByteBuffer.allocate(4 * 4) // four stereo PCM_16 frames

    private fun path(name: String): Path = temp.root.toPath().resolve(name)

    private fun output(name: String, sourceChannel: Int? = null) =
        WavOutput(FileChannel.open(path(name), CREATE, READ, WRITE), name, sourceChannel)

    private fun parts(first: List<WavOutput>, rotation: Rotation? = null) =
        WavParts(first, sampleRate = 48_000, channels = 2, format = SampleFormat.PCM_16, maxDataBytes = WavHeader.MAX_DATA_BYTES, rotation = rotation)

    @Test
    fun aTrackThatFailsMidBlockTakesTheBlockBackFromTheOthers() {
        val inst = output("t-inst.wav", 0)
        val mic = output("t-mic.wav", 1)
        val parts = parts(listOf(inst, mic))
        repeat(3) { parts.write(block.duplicate()) }
        mic.channel.close() // the next write to the mic file fails after the inst file took the block

        assertThrows(IOException::class.java) { parts.write(block.duplicate()) }
        parts.finish()

        val expected = WavHeader.BYTES + 3L * 4 * 2 // three blocks of four mono 16-bit frames
        assertEquals(expected, Files.size(path("t-inst.wav")))
        assertEquals(expected, Files.size(path("t-mic.wav")))
    }

    @Test
    fun aPartWhoseHeadersCannotBeWrittenIsDiscardedAndNeverAnnounced() {
        val events = mutableListOf<String>()
        val rotation = Rotation(
            partFrames = 4,
            onPartReady = { events += "ready $it" },
            discardPart = { events += "discard $it" },
        ) { part -> listOf(output("p$part.wav").also { it.channel.close() }) }
        val parts = parts(listOf(output("p1.wav")), rotation)
        parts.write(block.duplicate())

        assertThrows(IOException::class.java) { parts.write(block.duplicate()) }

        assertEquals(listOf("discard 2"), events)
        assertEquals(1, parts.part)
        parts.finish()
        assertEquals(WavHeader.BYTES + 16L, Files.size(path("p1.wav")))
    }

    @Test
    fun aSuccessfulSwitchIsAnnouncedOnce() {
        val events = mutableListOf<String>()
        val rotation = Rotation(partFrames = 4, onPartReady = { events += "ready $it" }, discardPart = { events += "discard $it" }) { part ->
            listOf(output("q$part.wav"))
        }
        val parts = parts(listOf(output("q1.wav")), rotation)
        repeat(3) { parts.write(block.duplicate()) }
        parts.finish()

        assertEquals(listOf("ready 2", "ready 3"), events)
    }
}
