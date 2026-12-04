package com.androidrecorder.capture.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmConversionTest {
    private fun le(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    @Test
    fun convertsInt32FullScaleAndKeepsLowBitsAboveFloatResolution() {
        val src = le(16).putInt(0, Int.MIN_VALUE).putInt(4, Int.MAX_VALUE).putInt(8, 0).putInt(12, 1 shl 8)
        val out = FloatArray(4)

        assertEquals(4, PcmConversion.toFloat(CaptureEncoding.PCM_32, src, 16, out, channels = 2))
        assertEquals(-1f, out[0], 0f)
        assertEquals(1f, out[1], 1e-7f)
        assertEquals(0f, out[2], 0f)
        assertEquals(1f / 8_388_608f, out[3], 0f)
    }

    @Test
    fun convertsPacked24WithSignExtension() {
        val bytes = byteArrayOf(
            0x00, 0x00, 0x80.toByte(), // -8388608 -> -1.0
            0xFF.toByte(), 0xFF.toByte(), 0x7F, // 8388607
            0x01, 0x00, 0x00, // 1 LSB
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), // -1 LSB
        )
        val src = le(bytes.size).put(bytes)
        val out = FloatArray(4)

        assertEquals(4, PcmConversion.toFloat(CaptureEncoding.PCM_24_PACKED, src, bytes.size, out, channels = 2))
        assertEquals(-1f, out[0], 0f)
        assertEquals(8_388_607f / 8_388_608f, out[1], 0f)
        assertEquals(1f / 8_388_608f, out[2], 0f)
        assertEquals(-1f / 8_388_608f, out[3], 0f)
    }

    @Test
    fun convertsWholeFramesOnlyAndNeverOverrunsTheOutput() {
        val src = le(24)
        assertEquals(4, PcmConversion.toFloat(CaptureEncoding.PCM_32, src, 20, FloatArray(8), channels = 2))
        assertEquals(2, PcmConversion.toFloat(CaptureEncoding.PCM_32, src, 24, FloatArray(3), channels = 2))
        assertEquals(8, PcmConversion.toFloat(CaptureEncoding.PCM_24_PACKED, src, 24, FloatArray(8), channels = 2))
        assertEquals(6, PcmConversion.toFloat(CaptureEncoding.PCM_24_PACKED, src, 21, FloatArray(8), channels = 2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBigEndianBuffers() {
        PcmConversion.toFloat(CaptureEncoding.PCM_32, ByteBuffer.allocate(8), 8, FloatArray(2), channels = 2)
    }
}
