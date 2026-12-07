package com.androidrecorder.capture.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What a WAV file's header says, checked against the file size. [declaredDataBytes] is what the
 * header claims; [availableDataBytes] is what the file actually holds after [dataOffset].
 */
data class WavInfo(
    val formatTag: Int,
    val channels: Int,
    val sampleRate: Int,
    val bitsPerSample: Int,
    val dataOffset: Long,
    val declaredDataBytes: Long,
    val availableDataBytes: Long,
) {
    val frameBytes: Int get() = channels * bitsPerSample / 8

    /** The header was finalised: it declares exactly the data the file holds. */
    val isComplete: Boolean get() = declaredDataBytes == availableDataBytes

    /** Playable length: whole frames actually present, whatever the header claims. */
    val frames: Long get() = if (frameBytes > 0) availableDataBytes / frameBytes else 0

    val durationMs: Long get() = if (sampleRate > 0) frames * 1000 / sampleRate else 0

    val formatLabel: String
        get() = when (formatTag) {
            SampleFormat.PCM_16.formatTag.toInt() -> "$bitsPerSample-bit PCM"
            SampleFormat.FLOAT_32.formatTag.toInt() -> "$bitsPerSample-bit float"
            else -> "format $formatTag"
        }
}

/** Parses RIFF/WAVE headers by walking chunks, so headers other than the canonical 44 bytes also work. */
object WavHeaderReader {
    /** Enough for `fmt ` plus a few small chunks before `data`. */
    const val PROBE_BYTES = 512

    /** [head] is the start of the file (at least [WavHeader.BYTES]); returns null if it is not a usable WAV. */
    fun parse(head: ByteBuffer, fileSize: Long): WavInfo? {
        val b = head.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val limit = b.limit()
        if (limit < 12 || tag(b, 0) != "RIFF" || tag(b, 8) != "WAVE") return null
        var offset = 12
        var fmt: IntArray? = null
        while (offset + 8 <= limit) {
            val id = tag(b, offset)
            val size = b.getInt(offset + 4).toLong() and 0xFFFF_FFFFL
            val body = offset + 8
            when (id) {
                "fmt " -> {
                    if (size < 16 || body + 16 > limit) return null
                    fmt = intArrayOf(
                        b.getShort(body).toInt() and 0xFFFF,
                        b.getShort(body + 2).toInt() and 0xFFFF,
                        b.getInt(body + 4),
                        b.getShort(body + 14).toInt() and 0xFFFF,
                    )
                }
                "data" -> {
                    val f = fmt ?: return null
                    if (f[1] <= 0 || f[2] <= 0 || f[3] <= 0 || f[3] % 8 != 0) return null
                    return WavInfo(
                        formatTag = f[0],
                        channels = f[1],
                        sampleRate = f[2],
                        bitsPerSample = f[3],
                        dataOffset = body.toLong(),
                        declaredDataBytes = size,
                        availableDataBytes = (fileSize - body).coerceAtLeast(0),
                    )
                }
            }
            // Chunks are padded to an even size. A chunk running past the probe ends the walk.
            val next = body + size + (size and 1)
            if (next > limit) return null
            offset = next.toInt()
        }
        return null
    }

    private fun tag(b: ByteBuffer, offset: Int): String = String(ByteArray(4) { b.get(offset + it) }, Charsets.US_ASCII)
}
