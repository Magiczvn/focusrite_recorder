package com.androidrecorder.capture.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Pull-based AAC-LC encoder over a [PcmSource]: [next] feeds PCM as needed and returns one encoded
 * frame at a time, so the muxer can interleave it with video by timestamp. Timestamps start at 0 and
 * come from the frame count, never from a clock.
 */
class AacEncoder(private val source: PcmSource, bitRate: Int = DEFAULT_BIT_RATE) : Closeable {
    class Sample(val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val info = MediaCodec.BufferInfo()
    private val pcm = ByteArray(FRAMES_PER_INPUT * source.frameBytes)
    private var framesFed = 0L
    private var inputDone = false
    private var outputDone = false
    private var sample: ByteBuffer = ByteBuffer.allocate(INITIAL_SAMPLE_BYTES)

    /** Known after [awaitFormat]; the muxer needs it before it can start. */
    var outputFormat: MediaFormat? = null
        private set

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, source.sampleRate, source.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, pcm.size)
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw IOException("the AAC encoder refused ${source.sampleRate} Hz x ${source.channels}: ${e.message}", e)
        }
    }

    fun awaitFormat(): MediaFormat {
        while (outputFormat == null) {
            if (step() != null) throw IOException("the AAC encoder produced audio before its format")
            if (outputDone) throw IOException("the AAC encoder ended without a format")
        }
        return checkNotNull(outputFormat)
    }

    /** The next encoded frame, or null once the source is exhausted and the encoder drained. The buffer is reused. */
    fun next(): Sample? {
        while (!outputDone) step()?.let { return it }
        return null
    }

    private fun step(): Sample? {
        if (!inputDone) feed()
        val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
        when {
            index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outputFormat = codec.outputFormat
            index >= 0 -> return drain(index)
        }
        return null
    }

    private fun feed() {
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index < 0) return
        val count = source.read(pcm)
        val pts = framesFed * 1_000_000L / source.sampleRate
        if (count < 0) {
            codec.queueInputBuffer(index, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
            return
        }
        checkNotNull(codec.getInputBuffer(index)).apply { clear(); put(pcm, 0, count) }
        codec.queueInputBuffer(index, 0, count, pts, 0)
        framesFed += count / source.frameBytes
    }

    private fun drain(index: Int): Sample? {
        try {
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            // Codec config (the AudioSpecificConfig) is already in the output format as csd-0.
            if (info.size == 0 || info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) return null
            val output = checkNotNull(codec.getOutputBuffer(index))
            if (sample.capacity() < info.size) sample = ByteBuffer.allocate(info.size)
            sample.clear()
            output.position(info.offset).limit(info.offset + info.size)
            sample.put(output).flip()
            info.offset = 0
            return Sample(sample, info)
        } finally {
            codec.releaseOutputBuffer(index, false)
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
        source.close()
    }

    companion object {
        const val DEFAULT_BIT_RATE = 256_000
        private const val FRAMES_PER_INPUT = 1024
        private const val INITIAL_SAMPLE_BYTES = 4096
        private const val TIMEOUT_US = 10_000L
    }
}
