package com.androidrecorder.capture.video

import com.androidrecorder.capture.audio.SampleFormat
import com.androidrecorder.capture.audio.WavHeader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmSourceTest {
    /** A stereo PCM16 WAV whose samples count up from [first], so order and gaps are visible. */
    private fun wav(frames: Int, first: Int = 0, declaredFrames: Int = frames, rate: Int = 48_000, format: SampleFormat = SampleFormat.PCM_16): ByteArray {
        val out = ByteArrayOutputStream()
        val header = WavHeader.build(declaredFrames * 4L, rate, 2, format)
        out.write(header.array(), 0, header.limit())
        for (i in 0 until frames * 2) {
            val v = first + i
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        return out.toByteArray()
    }

    private fun part(bytes: ByteArray) = WavPart(bytes.size.toLong()) { ByteArrayInputStream(bytes) }

    private fun readAll(source: PcmSource, chunk: Int = 12): ShortArray {
        val all = ByteArrayOutputStream()
        val buffer = ByteArray(chunk)
        while (true) {
            val n = source.read(buffer)
            if (n < 0) break
            all.write(buffer, 0, n)
        }
        val bytes = all.toByteArray()
        return ShortArray(bytes.size / 2) { ((bytes[2 * it].toInt() and 0xFF) or (bytes[2 * it + 1].toInt() shl 8)).toShort() }
    }

    @Test
    fun partsReadAsOneStreamInWholeFrames() {
        val source = PcmSource(listOf(part(wav(5)), part(wav(3, first = 10))))
        assertEquals(48_000, source.sampleRate)
        assertEquals(2, source.channels)
        val samples = readAll(source, chunk = 14)
        assertArrayEquals(ShortArray(16) { it.toShort() }, samples)
    }

    @Test
    fun aPartWithAnUnfinishedHeaderStillGivesItsWholeFrames() {
        // Header says 0 bytes (killed before the first rewrite); 4 frames plus 1 stray byte are on disk.
        val bytes = wav(4, declaredFrames = 0) + byteArrayOf(7)
        val samples = readAll(PcmSource(listOf(part(bytes))))
        assertArrayEquals(ShortArray(8) { it.toShort() }, samples)
    }

    @Test
    fun skipDropsLeadingFramesAcrossParts() {
        val source = PcmSource(listOf(part(wav(3)), part(wav(3, first = 6))))
        assertEquals(4, source.skipFrames(4))
        assertArrayEquals(shortArrayOf(8, 9, 10, 11), readAll(source))
        assertEquals(0, source.skipFrames(10))
    }

    @Test
    fun emptyPartsAreSkipped() {
        val samples = readAll(PcmSource(listOf(part(wav(0)), part(wav(2)), part(wav(0)))))
        assertArrayEquals(shortArrayOf(0, 1, 2, 3), samples)
    }

    @Test(expected = IOException::class)
    fun aTakeWithNoAudioIsRefused() {
        PcmSource(listOf(part(wav(0))))
    }

    @Test(expected = IOException::class)
    fun floatPartsAreRefused() {
        PcmSource(listOf(part(wav(2, format = SampleFormat.FLOAT_32))))
    }

    @Test(expected = IOException::class)
    fun partsWithDifferentRatesAreRefused() {
        val source = PcmSource(listOf(part(wav(1)), part(wav(1, rate = 44_100))))
        readAll(source)
    }

    @Test
    fun oneChannelReadsAsMonoAcrossParts() {
        // Interleaved samples count 0,1,2,...: channel 2 is the odd ones.
        val source = PcmSource(listOf(part(wav(3)), part(wav(2, first = 6))), onlyChannel = 1)
        assertEquals(1, source.channels)
        assertEquals(2, source.frameBytes)
        assertArrayEquals(shortArrayOf(1, 3, 5, 7, 9), readAll(source, chunk = 6))
    }

    @Test
    fun oneChannelSkipCountsMonoFrames() {
        val source = PcmSource(listOf(part(wav(5))), onlyChannel = 0)
        assertEquals(3, source.skipFrames(3))
        assertArrayEquals(shortArrayOf(6, 8), readAll(source))
    }

    @Test(expected = IOException::class)
    fun aChannelOutsideTheTakeIsRefused() {
        PcmSource(listOf(part(wav(2))), onlyChannel = 2)
    }

    @Test
    fun theGainScalesEverySampleRead() {
        val source = PcmSource(listOf(part(wav(2))), onlyChannel = 1, gain = 2.0)
        assertArrayEquals(shortArrayOf(2, 6), readAll(source, chunk = 2))
    }
}
