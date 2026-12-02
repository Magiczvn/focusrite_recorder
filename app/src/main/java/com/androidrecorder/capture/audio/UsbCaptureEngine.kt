package com.androidrecorder.capture.audio

import android.Manifest
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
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
 * normally the engine owns the [WavFloatWriter] and closes it when the loop ends; if [start]
 * throws, the caller still owns it. One capture at a time: [start] fails until the previous
 * loop has fully exited, which [join] reports.
 */
class UsbCaptureEngine(
    private val audioManager: AudioManager,
    private val onEvent: (CaptureEvent) -> Unit,
) {
    private class Session {
        val stopRequested = AtomicBoolean(false)

        /** Set once the platform routes this record to another known device; later blocks are not ours. */
        val routedAway = AtomicBoolean(false)
        lateinit var thread: Thread
    }

    private val lock = Any()
    private var session: Session? = null

    /** True until the capture thread has exited, i.e. while the record and the file are still open. */
    val isRunning: Boolean get() = synchronized(lock) { session?.thread?.isAlive == true }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(device: AudioDeviceInfo, config: CaptureConfig, writer: WavFloatWriter, meter: LevelMeter) {
        synchronized(lock) {
            check(session?.thread?.isAlive != true) { "previous capture has not finished" }
            val opened = CaptureRecordFactory.open(audioManager, device, config)
            val record = opened.record
            try {
                val next = Session()
                val routingListener = AudioRouting.OnRoutingChangedListener { routing ->
                    val routed = routing.routedDevice
                    // One UI reroutes to the built-in mic on unplug instead of failing the read.
                    // Set before the event so the read loop drops the first foreign block.
                    if (routed != null && routed.id != device.id) next.routedAway.set(true)
                    onEvent(CaptureEvent.RoutingChanged(routed?.describe(), routed?.id == device.id, writer.framesWritten))
                }
                record.addOnRoutingChangedListener(routingListener, Handler(Looper.getMainLooper()))
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "AudioRecord did not start recording" }

                next.thread = thread(start = false, name = "usb-capture") {
                    readLoop(next, opened, config.encoding, routingListener, writer, meter)
                }
                writer.start()
                val routed = record.routedDevice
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
        routingListener: AudioRouting.OnRoutingChangedListener,
        writer: WavFloatWriter,
        meter: LevelMeter,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val record = opened.record
        val reader = PcmBlockReader(encoding, opened.bufferSamples, CaptureConfig.CHANNEL_COUNT)
        val buffer = reader.out
        val startNanos = System.nanoTime()
        var reason = StopReason.REQUESTED
        var deviceFormatReported = false
        try {
            while (!session.stopRequested.get()) {
                val count = reader.read(record)
                if (count > 0 && session.routedAway.get()) {
                    // Audio from another device (e.g. the built-in mic) never reaches the file; the
                    // service stops the capture on the RoutingChanged event.
                    continue
                } else if (count > 0) {
                    meter.process(buffer, count)
                    writer.offer(buffer, count)
                    if (!deviceFormatReported) {
                        // One-off platform query once audio is flowing; not repeated per block.
                        deviceFormatReported = true
                        onEvent(deviceFormatOf(record))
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
            runCatching { record.removeOnRoutingChangedListener(routingListener) }
            runCatching { record.stop() }
            runCatching { record.release() }
            runCatching { writer.close() }
            val durationMs = (System.nanoTime() - startNanos) / 1_000_000
            val writerFailure = writer.failure?.let { it.message ?: it.javaClass.simpleName }
            onEvent(CaptureEvent.Stopped(reason, writer.framesWritten, durationMs, writer.droppedBlocks, writerFailure))
        }
    }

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
}
