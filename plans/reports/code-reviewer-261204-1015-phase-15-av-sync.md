# Code review: phase 15 A/V sync (uncommitted, feat/ui-redesign)

Scope: VideoEncoderSession, SurfaceVideoEncoder, UsbCaptureEngine clock, TakeTimeline, VideoTake, VideoViewModel, TakeCountdown, VideoTakeAudio, TakeFinisher, VideoMuxer, TakeWavAligner. Static review only; no gradle/adb run.

Verified correct: lead sign (lead = video0 - audio0; positive skips WAV frames in VideoMuxer.prepareAudio and TakeWavAligner; negative delays/pads, both consistent); setOrientationHint before muxer.start; muxer.stop with zero samples only reachable via first-write failure and is wrapped in runCatching; finish() cannot run twice for one job (pending CAS gate); audioClock is reset per capture (CaptureService builds a fresh CaptureStatus); invalid clock still emits AudioClock START after 2 s so the take never hangs on it; COUNTDOWN events (repeat AudioRecording, late CountdownDone after stop, VideoStarted) are ignored correctly; capture-thread invariant kept (preallocated AudioTimestamp, one event per capture).

## High

1. **Dead encoder leaves `pending` stuck: every later take fails until the camera rebinds.** VideoEncoderSession.kt:104-112 and :56-61. When the drain loop exits on an exception (CodecException, or anything outside the inner try), `finally` releases the codec and the surface but never sets `closed`; SurfaceVideoEncoder keeps the session. Next `begin()`: `check(!closed)` passes, CAS stores the job (:59), `codec.setParameters` (:60) throws IllegalStateException on the released codec. VideoViewModel catches and ends the take, but `pending` now holds a job no thread will ever finish, so all further takes fail with "a recording is already running". Also the input surface is released while the camera still renders into it (:111), which can error the capture session (preview included).
   Fix: in `finally` set `closed.set(true)` before reading `pending`; in `begin()` wrap `setParameters` in try/catch that does `pending.compareAndSet(job, null)` and rethrows; after the CAS re-check `closed` and undo if set. Optionally have SurfaceVideoEncoder drop the dead session (callback) so `startRecording` says "not streaming" / triggers a rebind.

2. **Writer construction is outside the per-file try: a muxer open failure kills the encoder for the whole camera session.** VideoEncoderSession.kt:87-92. `Writer(...)` (MediaMuxer ctor IOException, addTrack/start ISE) and `checkNotNull(format)` run outside the inner try at :93-100, so a per-file problem (storage full, file not creatable) reaches the outer catch, ends the drain thread, and then lands in finding 1. Fix: move the Writer creation (and the Started post) into the inner try so it calls `finish(job, writer, "the video could not be written")` and the encoder keeps running. Also release the muxer if `addTrack`/`start` throws inside Writer.init (currently leaked).

## Medium

3. **Non-16-bit take WAVs are silently left unaligned but reported as synced and clean.** TakeWavAligner.kt:33, TakeFinisher.kt:109-110, TakeReport.kt:195. Video takes take the encoding from Record settings (`settingsStore.load().toCaptureConfig()`, VideoViewModel.kt:130), which can be FLOAT/PCM_32/PCM_24 -> FLOAT_32 WAV. The aligner returns false ("not 16-bit PCM"), the return value is ignored, the result is `WithSound(synced = true)` and the toast says "Saved ..." with no error. The user's WAV does not start at the MP4's start, contrary to the docstring. Fix: support FLOAT_32 (same byte-wise cut/pad, header via `WavHeader.build(..., SampleFormat.FLOAT_32)`), or carry the align result into the Result/toast ("WAV not trimmed").

4. **SurfaceVideoEncoder.open closes the previous session before CameraX is done with its surface.** SurfaceVideoEncoder.kt:59. A new SurfaceRequest can arrive while the old surface is still attached (reconfigure/rebind); `session?.close()` makes the drain thread release codec + surface within ~10 ms, so the camera can hit an abandoned BufferQueue. The old session is already closed by its own provideSurface result listener (:62-65), so the early close is redundant. Fix: drop line 59; only null the reference (any running recording should be stopped by the caller, or end via the result listener). If open fails (:53-57) also clear `session` when appropriate so `startRecording` does not target a stale session.

5. **Clock retry deadline uses the writer thread's disk progress.** UsbCaptureEngine.kt:154. `writer.framesWritten` advances only after `writeBlock` hits storage (WavWriter.kt:168). If storage stalls in the first seconds (or blocks are dropped), the 2 s fallback never triggers while getTimestamp keeps failing, so AudioClock is never emitted, the take sits in STARTING, and the user's Stop then counts as a cancel and discards the WAV. Fix: count frames read on the capture thread (a local `Long += count / channels`) for the deadline, and use that too for `framesWritten` in the event.

6. **Codec leak when encoder init fails.** VideoEncoderSession.kt:44-53, :168-169. If `configure(base)`, `createInputSurface`, `codec.start()` or thread start throws, the MediaCodec is never released (SurfaceVideoEncoder.kt:53 just logs). Hardware encoder instances are limited; repeated binds can exhaust them. Fix: create inside try and `codec.release()` on failure (and `surface.release()` if created).

## Low

7. **Stop drops the frames still inside the encoder.** VideoEncoderSession.kt:77-80. Stop finishes the file on the next loop pass without draining output for frames captured before the stop (encoder latency, a few frames). End of video is slightly earlier than the press. Fix: record the stop time (BOOTTIME/uptime) in the job and keep writing until a frame's pts passes it (or a short timeout).

8. **Cancelled take whose ViewModel is cleared keeps the warm-up WAV.** VideoViewModel.kt:70-74. `onCleared` dispatches Stop (cancelled), but `viewModelScope` is then cancelled, so AudioEnded never arrives, `onTakeEnded`/`discard` never run; the warm-up WAV (and for non-cancelled takes the camera file) is orphaned. Acceptable (keeps data) but contradicts "nothing is kept".

9. **Aligner restore can collide with an undeleted pending copy.** TakeWavAligner.kt:49-50. If deleting the aligned pending item fails, renaming the original back to `<take>.wav` competes with that pending item's name; MediaStore may rename to "(1)" or the update fails, leaving "-uncut". No data loss. Also `resolver.delete(original)` returning 0 (:45) is treated as success, leaving both copies.

10. **Encoder runs at 17 Mbps whenever the Video tab is open.** VideoEncoderSession design. Not a correctness bug; thermal/battery cost on long idle previews. Consider pausing (dropping) at the camera side or a lower idle bitrate if it shows on device.

## Unresolved questions
- Does `RecordingName.parse("<take>-uncut.wav")` yield a different session? If it parses as the take, a leftover "-uncut" makes `takeWavs` size 2 (align skipped, safe) but `discard()` on a cancelled take with the same name would delete it too.
- `AudioRecord.getTimestamp().framePosition` is assumed to equal WAV frame index (client frames read). Holds only with zero dropped blocks and no routedAway-discarded blocks before the clock read; worth logging `droppedBlocks` with `av_clock`.
- CameraX 1.3.4 VideoOutput defaults (`getStreamInfo`, `getMediaCapabilities`) not checked against source; device test is the authority.
