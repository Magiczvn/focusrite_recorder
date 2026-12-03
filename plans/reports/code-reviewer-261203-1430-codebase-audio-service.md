# Code review: audio/ + service/ (2026-12-03)

Scope: `app/src/main/java/com/androidrecorder/capture/audio/` (13 files), `.../service/` (6 files), their JVM tests read for coverage only.
Method: static reading of the tree on disk (branch `feat/ui-redesign`, uncommitted changes included). No Gradle, no adb, no device. Nothing here was reproduced at runtime.

Counts: Critical 0, Important 2, Minor 3.

Paths below are relative to `app/src/main/java/com/androidrecorder/capture/`.

---

## Important

### I1. A stop that the capture thread never confirms has no recovery; the app stays in STOPPING until the process dies

Files: `audio/UsbCaptureEngine.kt:89-91`, `:115-116`, `:149`; `service/CaptureService.kt:49-51`, `:95-98`, `:119-127`; `audio/WavWriter.kt:108`.

```kotlin
// UsbCaptureEngine.kt
fun stop() { synchronized(lock) { session?.stopRequested?.set(true) } }      // :89-91
while (!session.stopRequested.get()) { val count = reader.read(record)       // :115-116, READ_BLOCKING
runCatching { writer.close() }                                               // :149 -> worker.join(), no timeout
// CaptureService.kt
private val stopWatchdog = Runnable { if (engine.isRunning) markStopTimedOut("watchdog", STOP_TIMEOUT_MS) }  // :49-51
if (phase != CapturePhase.STARTING && phase != CapturePhase.RECORDING) return                                // :121
if (current.isActive || engine.isRunning) { CaptureLog.line("start_refused", ...); return }                  // :95-98
```

The stop flag is only looked at between reads. Nothing calls `record.stop()` from outside the capture thread, so a read that does not return is never interrupted. The watchdog only sets `stopTimedOut`.

Scenario: recording; the HAL stops delivering frames without invalidating the stream (USB path stalls), or the writer thread is stuck in a MediaStore/FUSE write. User taps Stop. Phase goes STOPPING, the flag is set, the capture thread stays in `read()` (or in `writer.close()` -> `worker.join()`). After 3 s `stopTimedOut=true`. From then on:
- `stopCapture` returns early (phase is STOPPING), so the notification Stop action and the UI Stop do nothing.
- `startCapture` is refused, with a log line only, no state change the UI can show.
- `Stopped` is never emitted, so `finishCapture` never runs: foreground notification, `deviceWatch`, the 100 ms metrics ticker, the `AudioRecord` and the file descriptors stay open.
- The file never gets its final header (the last periodic header is at most 2 s behind, so it is readable, and `fileIsFinal` is correctly false).
- If the service instance is destroyed (`onDestroy` joins 1 s, `:81`), `CaptureState` is process-scoped and stays STOPPING; a new service instance has a fresh engine but `current.isActive` still refuses every start.
Only force-stopping the app recovers.

Severity: Important. Confidence: high that there is no recovery path once the thread does not return; low that `read()` actually blocks indefinitely on this phone (on unplug One UI reroutes and reads continue, per `docs/system-architecture.md:60`). Not verified on a device.

Fix direction: keep the `AudioRecord` in `Session`; when the watchdog fires and the thread is alive, call `record.stop()` from the main thread (it makes a blocked read return; guard against use after release with a flag set under `lock` before `release()`). Have refused starts surface in `CaptureState`.

### I2. A capture silenced by the platform mid-recording is written as digital silence and reported as a clean, final take

File: `audio/UsbCaptureEngine.kt:123-127`, `:156-165`.

```kotlin
if (!deviceFormatReported) {
    // One-off platform query once audio is flowing; not repeated per block.
    deviceFormatReported = true
    onEvent(deviceFormatOf(record))        // silenced = active.isClientSilenced, sampled once
}
```

`isClientSilenced` is read once, after the first block. No `AudioManager.AudioRecordingCallback` (or `AudioRecord.registerAudioRecordingCallback`) is registered anywhere in `app/src/main` (grep: no hits), so later changes are never seen.

Scenario: recording runs; a phone call starts, or another app with a higher-priority capture use case takes the input. Android's concurrent-capture policy keeps this `AudioRecord` running but delivers zeros. `read()` keeps returning full blocks, the writer keeps writing, no event is emitted. On stop: `reason=REQUESTED`, no `writerFailure`, `fileIsFinal=true`, no error or warning in `CaptureStatus`. The take contains silence from that point; the only hint is the meter sitting at zero, which nobody sees with the screen off.

Severity: Important (silent loss of the content of a take, reported as success). Confidence: medium. The code path is certain; that this phone silences an UNPROCESSED USB capture in those situations is platform behaviour I did not verify.

Fix direction: register an `AudioRecordingCallback` on the main handler for the life of the record, emit an event when this session's configuration flips `isClientSilenced`, and carry it into `CaptureStatus.warning`/`error` so the finish is not clean.

---

## Minor

### M1. Blocks from another input can reach the file before `routedAway` is set; a mismatch at start never sets it

File: `audio/UsbCaptureEngine.kt:49-56`, `:64-69`, `:117-122`.

```kotlin
if (routed != null && routed.id != device.id) next.routedAway.set(true)   // :53, runs on the main looper
val routed = record.routedDevice                                          // :64
... routedToRequested = routed?.id == device.id,                          // :69, routedAway not touched
```

(a) `routedAway` is set from a listener dispatched on the main looper, after the platform has already rerouted. Every block read between the reroute and that dispatch is forwarded to the writer. A busy main thread widens the window.
(b) If `record.routedDevice` right after `startRecording()` is already another known device, `Started` carries `routedToRequested=false` and the service stops with ROUTE_MISMATCH, but `routedAway` stays false unless the listener also fires. Blocks are written until the stop flag is seen (main-thread round trip plus one blocking read).
Result in both cases: a kept file whose tail (a) or whole content (b) is from the built-in mic, while the UI banner says "audio from that input was not recorded" (`ui/RecorderUiState.kt:49`). The mismatch is shown, so the invariant's "emit and show" holds; the file content claim does not.

Severity: Minor. Confidence: medium on the code; the size of the window and whether (b) happens on this phone are not verified.
Fix for (b): set `next.routedAway` in `start()` when `routed != null && routed.id != device.id`. For (a), the listener cannot be made earlier; trimming is possible because `RoutingChanged.framesWritten` is already captured, or soften the UI sentence.

### M2. After an I/O failure the files of one session can differ in length, and the failing file keeps bytes its header does not declare

Files: `audio/WavParts.kt:50`, `audio/WavTrack.kt:52-58`.

```kotlin
tracks.forEach { track -> onTrack(track) { write(block) } }                       // WavParts:50
while (data.hasRemaining()) position += output.channel.write(data, position)      // WavTrack:56
dataBytes += count                                                                // WavTrack:57, only after the whole block
```

Scenario: output BOTH or SPLIT, storage fills during block N. Track 1 writes block N and counts it; track 2 throws part-way. `finish()` then finalises track 1 with N blocks and track 2 with N-1 blocks plus undeclared trailing bytes. `WavInfo.isComplete` is false for track 2 and `WavInfo.frames` (which trusts the file size, `WavHeaderReader.kt:25`) counts the partial block. Contradicts the class contract "all files of one writer always hold the same frames" (`WavWriter.kt:19-20`). `fileIsFinal` is correctly false and the user is told about the write error.
Tests cover equal length at the size limit (`WavWriterSplitTest.sizeLimitStopsEveryFileAtTheSameFrameAndNamesTheFile`), not after an I/O failure.

Severity: Minor. Confidence: high (code reading).

### M3. A failed rotation leaves the new part's files on disk, empty or header-less, and already listed in `filePaths`

Files: `audio/WavParts.kt:78-93`, `service/CaptureSessionFiles.kt:31-36`.

```kotlin
val created = createPart(session, part, suffixes)
onPartOpened(part, created)                 // announced before anything is written
...
finish()?.let { failure -> next.forEach { it.close() }; throw failure }   // closed, not deleted
tracks = next; part = nextPart; partInputBytes = 0
writeHeaders()                              // can throw on a full disk
```

Scenario: timed parts, storage nearly full. `createPart` succeeds (an empty MediaStore row costs nothing). Then either finalising the old part fails, or `writeHeaders()` on the new part fails. The capture stops with a write error (correct), but the new part's 0-byte WAVs stay in `Recordings/UsbCapture` and in `CaptureStatus.filePaths`. `WavHeaderReader.parse` returns null for them, so how the recordings list shows them depends on `storage/` (out of scope, not checked).

Severity: Minor. Confidence: medium-high (code reading; not exercised by `WavWriterRotationTest`, which covers a failed open, not a failure after a successful open).

---

## Checked and sound

- WAV header math: `MAX_DATA_BYTES = 0xFFFFFFFF - 36`, unsigned size fields, limit rounded down to a whole frame, data size always even so no pad byte is needed (`WavHeader.kt`, `WavTrack.kt:36-37`).
- Killed process: header written at open, at every rotation, and every 2 s with positional writes; the reader uses the real file size when the header is behind.
- Rotation: the next part is opened before the current one is finalised; all tracks rotate together; an oversize first block fails instead of looping; no sample lost or duplicated at the boundary.
- `fileIsFinal`: I found no path where it is true for a file that was not finalised. Size limit, I/O error, failed `force`, failed rotation and a failure during the final drain all reach `Stopped.writerFailure`. Dropped blocks do not clear it, but they are reported separately (`Stopped.droppedBlocks`, metrics).
- Bounded queue: at most `queueCapacity` buffers exist, `offer` never blocks, a drop is counted only when the pool is exhausted, not after close or failure.
- Capture-thread invariant: the loop reads, meters and offers. No file I/O or logging per block. Allocation happens only while the buffer pool warms up. One binder query (`activeRecordingConfiguration`) after the first block, once per capture.
- Ownership on error paths: `CaptureRecordFactory.build`, `UsbCaptureEngine.start`, `WavWriter`/`WavParts` constructors, `openSession` and `beginEngine` each release the record, close the channels and delete the files they created.
- Double start and start during stop: refused by the phase check and by `engine.isRunning`; `engine.start` also checks under its lock. Stop flags are per session, so a stale stop cannot hit a new capture.
- Thread visibility: shared state is atomic, volatile, lock-guarded or handed over by `Thread.start`. `CaptureState` is written from the main thread only.
- Foreground start: `startService` + `startForeground(..., TYPE_MICROPHONE)` with `RuntimeException` caught and reported as FAILED; RECORD_AUDIO checked first; manifest declares both foreground-service permissions and the type.
- Detach mid-capture: device callback and routing listener both lead to a stop; `ERROR_DEAD_OBJECT` and other negative reads end the loop with their own reason.
- Unbind and service teardown: the service is started, so it outlives the binding; `finishCapture` and `onDestroy` remove the callbacks, the device watch and the ticker.
- `LevelMeter`, `PcmConversion`, `WavHeaderReader` chunk walk: no defect found.

## Unresolved questions

1. Does `AudioRecord.read(READ_BLOCKING)` ever block without returning on the S22 Ultra when the Scarlett's USB path stalls (I1)? Needs a device test; the missing recovery is there either way.
2. Does this phone silence an UNPROCESSED USB capture during a call or when another app records (I2)? Needs a device test.
3. Does the platform fire the routing listener for the initial route after `startRecording()`? If it always does, M1(b) shrinks to the same latency window as M1(a).
4. No JVM tests exist for `UsbCaptureEngine`, `CaptureService`, `CaptureSessionFiles` or `MetricsPublisher`; the stop, route and lifecycle paths rest on device tests only.
5. The `CLAUDE.md` handed to this review session named `service/UsbKeepAwake` and a USB autosuspend note. Neither is in the tree or in `CLAUDE.md` on disk. Reviewed against the on-disk version; flagging in case a change was expected to be here.
