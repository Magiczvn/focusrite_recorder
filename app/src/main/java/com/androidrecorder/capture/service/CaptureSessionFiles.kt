package com.androidrecorder.capture.service

import com.androidrecorder.capture.audio.CaptureConfig
import com.androidrecorder.capture.audio.Rotation
import com.androidrecorder.capture.audio.WavOutput
import com.androidrecorder.capture.audio.WavWriter
import com.androidrecorder.capture.storage.RecordingStore
import com.androidrecorder.capture.storage.RecordingTarget
import java.time.LocalDateTime

/** The first part's files and the writer that fills them and opens every later part. */
internal class CaptureSessionFiles(val firstPart: List<RecordingTarget>, val writer: WavWriter)

/**
 * Creates the files of a capture session. Parts are numbered from the start when they are timed
 * ([CaptureConfig.partMinutes]); otherwise only parts after the first carry a number.
 * [onPartOpened] is called on the writer thread for every part from 2 on, once it is being written;
 * a part whose switch failed is deleted instead and never announced.
 */
internal fun RecordingStore.openSession(
    config: CaptureConfig,
    now: LocalDateTime,
    onPartOpened: (part: Int, targets: List<RecordingTarget>) -> Unit,
): CaptureSessionFiles {
    val files = config.output.files
    val suffixes = files.map { it.suffix }
    val session = RecordingStore.sessionName(now)
    fun outputs(created: List<RecordingTarget>) =
        created.zip(files) { target, file -> WavOutput(target.channel, target.relativePath, file.sourceChannel) }

    val first = createPart(session, if (config.partMinutes != null) 1 else null, suffixes)
    // Writer thread only, like every Rotation callback.
    val pending = HashMap<Int, List<RecordingTarget>>()
    val rotation = Rotation(
        config.partFrames,
        onPartReady = { part -> pending.remove(part)?.let { onPartOpened(part, it) } },
        discardPart = { part -> pending.remove(part)?.let(::delete) },
    ) { part ->
        // Writer thread: the MediaStore I/O of a new part never blocks the capture thread.
        val created = createPart(session, part, suffixes)
        pending[part] = created
        outputs(created)
    }
    try {
        val writer = WavWriter(
            outputs(first), config.sampleRate, CaptureConfig.CHANNEL_COUNT, config.encoding.fileFormat, rotation = rotation,
        )
        return CaptureSessionFiles(first, writer)
    } catch (e: Exception) {
        delete(first)
        throw e
    }
}
