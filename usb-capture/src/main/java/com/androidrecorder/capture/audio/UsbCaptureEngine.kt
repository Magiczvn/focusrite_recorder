package com.androidrecorder.capture.audio

import android.Manifest
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioRouting
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.annotation.RequiresPermission
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Captures PCM from one USB input through [AudioRecord] and hands it on as float.
 *
 * The read loop only reads, meters and hands blocks to the writer queue. Once [start] returns
 * normally the engine owns the [WavWriter] and closes it when the loop ends; if [start]
 * throws, the caller still owns it. One capture at a time: [start] fails until the previous
 * loop has fully exited, which [join] reports.
 */
class UsbCaptureEngine(
    private val audioManager: AudioManager,
    private val onEvent: (CaptureEvent) -> Unit,
) {
    private class Session(val record: AudioRecord) {
        val stopRequested = AtomicBoolean(false)

        /** Set once the platform routes this record to another known device; later blocks are not ours. */
        val routedAway = AtomicBoolean(false)

        /** Guarded by the engine lock: once true, nothing outside the capture thread may touch [record]. */
        var released = false
        lateinit var thread: Thread
    }

    private val lock = Any()
    private var session: Session? = null

    /** True until the capture thread has exited, i.e. while the record and the file are still open. */
    val isRunning: Boolean get() = synchronized(lock) { session?.thread?.isAlive == true }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(device: AudioDeviceInfo, config: CaptureConfig, writer: WavWriter, meter: LevelMeter) {
        synchronized(lock) {
            check(session?.thread?.isAlive != true) { "previous capture has not finished" }
            val opened = CaptureRecordFactory.open(audioManager, device, config)
            val record = opened.record
            try {
                val next = Session(record)
                val routingListener = AudioRouting.OnRoutingChangedListener { routing ->
                    val routed = routing.routedDevice
                    // One UI reroutes to the built-in mic on unplug instead of failing the read.
                    // Set before the event so the read loop drops the first foreign block.
                    if (routed != null && routed.id != device.id) next.routedAway.set(true)
                    onEvent(CaptureEvent.RoutingChanged(routed?.describe(), routed?.id == device.id, writer.framesWritten))
                }
                val mainHandler = Handler(Looper.getMainLooper())
                record.addOnRoutingChangedListener(routingListener, mainHandler)
                val silenceWatch = SilenceWatch(record, mainHandler, { writer.framesWritten }, onEvent).also { it.register() }
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "AudioRecord did not start recording" }

                next.thread = thread(start = false, name = "usb-capture") {
                    readLoop(next, opened, config.encoding, Listeners(routingListener, silenceWatch), writer, meter)
                }
                writer.start()
                val routed = record.routedDevice
                // Another known device from the very start: nothing it delivers may reach the file.
                if (routed != null && routed.id != device.id) next.routedAway.set(true)
                onEvent(
                    CaptureEvent.Started(
                        requestedDevice = device.describe(),
                        routedDevice = routed?.describe(),
                        routedToRequested = routed?.id == device.id,
                        requestedRate = config.sampleRate,
                        requestedSource = config.source,
                        requestedEncoding = config.encoding,
                        requestedLayout = config.layout,
                        sourceUsed = opened.sourceUsed,
                        unprocessedSupported = opened.unprocessedSupported,
                        bufferFrames = opened.bufferSamples / CaptureConfig.CHANNEL_COUNT,
                    ),
                )
                next.thread.start()
                session = next
            } catch (e: Throwable) {
                record.release()
                throw e
            }
        }
    }

    /** Asks the loop to stop. It ends after the read in progress returns; confirm with [join]. */
    fun stop() {
        synchronized(lock) { session?.stopRequested?.set(true) }
    }

    /**
     * Unblocks a capture thread stuck in [AudioRecord.read] after [stop]: stopping the record makes the
     * read return. Safe to call at any time; does nothing once the thread has released the record.
     * Returns false if there was nothing to abort. A writer stuck in storage I/O is not affected.
     */
    fun abort(): Boolean = synchronized(lock) {
        val current = session ?: return false
        if (current.released || !current.thread.isAlive) return false
        current.stopRequested.set(true)
        runCatching { current.record.stop() }.isSuccess
    }

    /** Waits for the capture thread. Returns true once it has exited and the file is finalised. */
    fun join(timeoutMs: Long): Boolean {
        val thread = synchronized(lock) { session?.thread } ?: return true
        thread.join(timeoutMs)
        return !thread.isAlive
    }

    private fun readLoop(
        session: Session,
        opened: OpenedRecord,
        encoding: CaptureEncoding,
        listeners: Listeners,
        writer: WavWriter,
        meter: LevelMeter,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val record = opened.record
        val reader = PcmBlockReader(encoding, opened.bufferSamples, CaptureConfig.CHANNEL_COUNT)
        val startNanos = System.nanoTime()
        var reason = StopReason.REQUESTED
        var deviceFormatReported = false
        // Preallocated: the clock is read on this thread without allocating.
        val clock = AudioTimestamp()
        var clockReported = false
        // Frames read on this thread: the clock deadline must not depend on the writer keeping up with storage.
        var framesRead = 0L
        try {
            while (!session.stopRequested.get()) {
                val count = reader.read(record)
                if (count > 0 && session.routedAway.get()) {
                    // Audio from another device (e.g. the built-in mic) never reaches the file; the
                    // service stops the capture on the RoutingChanged event.
                    continue
                } else if (count > 0) {
                    reader.forward(count, meter, writer)
                    if (!deviceFormatReported) {
                        // One-off platform query once audio is flowing; not repeated per block.
                        deviceFormatReported = true
                        onEvent(deviceFormatOf(record))
                    }
                    if (!clockReported) {
                        // The HAL may need a few blocks before it has a timestamp: retry per block, up to 2 s of audio.
                        val status = record.getTimestamp(clock, AudioTimestamp.TIMEBASE_BOOTTIME)
                        framesRead += count / CaptureConfig.CHANNEL_COUNT
                        if (status == AudioRecord.SUCCESS || framesRead >= CLOCK_RETRY_FRAMES) {
                            clockReported = true
                            onEvent(CaptureEvent.AudioClock(CaptureEvent.AudioClock.START, status, clock.framePosition, clock.nanoTime, writer.framesWritten))
                        }
                    }
                    val failure = writer.failure
                    if (failure != null) {
                        onEvent(CaptureEvent.WriteError(failure.message ?: failure.javaClass.simpleName))
                        reason = StopReason.WRITE_ERROR
                        break
                    }
                } else if (count == AudioRecord.ERROR_DEAD_OBJECT) {
                    onEvent(CaptureEvent.DeviceLost)
                    reason = StopReason.DEVICE_LOST
                    break
                } else if (count < 0) {
                    onEvent(CaptureEvent.ReadError(count))
                    reason = StopReason.READ_ERROR
                    break
                }
            }
        } finally {
            // Each step is isolated so one failure cannot leak the record, the file or the Stopped event.
            synchronized(lock) { session.released = true }
            runCatching { record.removeOnRoutingChangedListener(listeners.routing) }
            runCatching { listeners.silence.unregister() }
            runCatching {
                val status = record.getTimestamp(clock, AudioTimestamp.TIMEBASE_BOOTTIME)
                onEvent(CaptureEvent.AudioClock(CaptureEvent.AudioClock.END, status, clock.framePosition, clock.nanoTime, writer.framesWritten))
            }
            runCatching { record.stop() }
            runCatching { record.release() }
            runCatching { writer.close() }
            val durationMs = (System.nanoTime() - startNanos) / 1_000_000
            val writerFailure = writer.failure?.let { it.message ?: it.javaClass.simpleName }
            onEvent(CaptureEvent.Stopped(reason, writer.framesWritten, durationMs, writer.droppedBlocks, writerFailure))
        }
    }

    private class Listeners(val routing: AudioRouting.OnRoutingChangedListener, val silence: SilenceWatch)

    private fun deviceFormatOf(record: AudioRecord): CaptureEvent {
        val active = record.activeRecordingConfiguration ?: return CaptureEvent.DeviceFormatUnavailable
        val format = active.format
        return CaptureEvent.DeviceFormat(
            sampleRate = format.sampleRate,
            channelCount = format.channelCount,
            encoding = CaptureRecordFactory.encodingName(format.encoding),
            effects = active.effects.map { it.name },
            silenced = active.isClientSilenced,
        )
    }

    private companion object {
        const val CLOCK_RETRY_FRAMES = 2L * 48_000
    }
}
