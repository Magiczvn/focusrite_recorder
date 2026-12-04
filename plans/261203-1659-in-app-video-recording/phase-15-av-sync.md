# Phase 15: A/V sync with a 3-2-1 countdown

## Context links
- [plan.md](plan.md), [phase-14](phase-14-wav-to-aac-and-remux.md), `docs/device-test-protocol.md`, `scripts/analyze-wav.py`
- Code: `video/VideoTake.kt`, `video/VideoMuxer.kt`, `video/TakeFinisher.kt`, `video/CameraController.kt`, `ui/VideoViewModel.kt`, `audio/UsbCaptureEngine.kt`

## Overview
Priority: high | Status: In progress. Spikes done 2026-12-04 (`plans/reports/spike-261204-0945-av-sync-timestamps.md`); user chose option B: the app's own H.264 encoder behind a CameraX `VideoOutput`

Record pressed: the USB capture and the camera start at once and a 3-2-1 countdown runs over the preview. Both run through the countdown, so their start latency is hidden. At "0" the app takes the time T0. When finishing, both the MP4 and the kept WAV are cut to start at the same instant near T0, using each stream's own timestamps on the BOOTTIME clock. The countdown can be turned off; the alignment still applies.

## Decision after the spikes (2026-12-04)
- CameraX `Recorder` rebases the file to 0, so frame 0 is known only to +/-1 frame. Replaced by the app's own encoder (option B).
- `VideoOutput` + MediaCodec: each frame's PTS = sensor timestamp - (elapsedRealtimeNanos - nanoTime), within 7 us; a keyframe requested at "0" arrives within ~3 frames before it. So the MP4 starts on that keyframe (<0.1 s before "0"), not up to 1 s before.
- The camera file is written by the app (MediaMuxer, video only, absolute timestamps logged as its frame-0 BOOTTIME time); the after-stop AAC mux of phase 14 stays.
- The audio side is unchanged: `audio_clock` anchors work (status 0). Every MP4 so far has its sound ~0.3 s early (USB first frame ~0.55 s after start).

## Key insights
- The countdown alone does not sync anything. The offset comes from the different start latencies of CameraX and `AudioRecord`, and the mux assumes both start at 0 (`AUDIO_LEAD_US = 0`). Measured: MP4 ~0.58 s longer than the WAV (phase 14).
- The camera file has 30 fps and a keyframe every 1.00 s (ffprobe on `captures/261203-202230.mp4`). Copying H.264 without re-encoding can only start at a keyframe, so the MP4 starts at the last keyframe at or before T0: 0 to 1 s of countdown stays at the head. Re-encoding 1080p to cut exactly would cost about real time per take and lose quality; not worth it.
- Sync precision does not depend on the cut: the sound is cut at the exact sample matching the chosen video frame.
- Audio clock: `AudioRecord.getTimestamp(ts, TIMEBASE_BOOTTIME)` maps a frame position to a BOOTTIME time. WAV frame 0 is the first frame read (the engine writes every block it reads unless routed away, which ends the take). Not yet known whether the USB HAL on this phone answers it: spike.
- Video clock: the camera file's sample times start near 0, so they say nothing about BOOTTIME. CameraX 1.3.4 exposes no first-frame time. Candidate: a `Camera2Interop` session capture callback on `VideoCapture.Builder` logging `SENSOR_TIMESTAMP` per frame, then matching the file's frame times to those timestamps. `SENSOR_INFO_TIMESTAMP_SOURCE` must be REALTIME (= BOOTTIME); if UNKNOWN, convert with the measured `elapsedRealtimeNanos - nanoTime` offset. Spike decides.
- Drift: the Scarlett clocks the audio. Two audio anchors (start, stop) give the real sample rate against BOOTTIME; logged in ppm. 50 ppm is 30 ms over 10 minutes. Correcting it needs resampling: out of scope unless the 10-minute take shows > 20 ms.
- The capture-thread invariant holds: `getTimestamp` into a preallocated `AudioTimestamp`, read once after the first block and once before the stop, published through an atomic; no logging on that thread.

## Requirements
Functional
- Countdown 3-2-1 over the preview when Record is pressed (setting: 3 s or Off, saved, on the Video tab). Stop during the countdown cancels the take: both files are discarded and nothing is listed.
- The timer counts from T0. Unplug, tab close, Home or a camera error during the countdown end the take like during recording.
- At finish: the MP4 starts at the keyframe at or before T0; its sound starts at the matching sample. The kept WAV is cut to the same start sample so it lines up with the MP4 at 0 in an editor.
- With the countdown off: T0 = the later of the first video frame and the first audio frame.
- Logged: `av_clock` event with the timestamp source, both anchors, T0, the chosen keyframe, the audio skip in frames, the effective audio rate in ppm.
- No alignment data (spike fails at runtime, timestamp call errors): mux as today (offset 0), WAV not cut, the take report says "not synced".

Non-functional
- Alignment math is pure Kotlin with unit tests. Files stay under ~200 lines (`VideoViewModel` is at 192: the countdown and clock collection go in their own class).
- The WAV cut never risks the only copy: write the cut copy as a new pending item, publish it, then delete the original; on any failure keep the original.

## Architecture
```
Record ─► VideoTake STARTING ──START_AUDIO──► CaptureService/UsbCaptureEngine ──► AudioClock anchors (atomic)
                │           └─START_VIDEO──► CameraController ──► sensor timestamps (ring buffer)
                ▼
         COUNTDOWN (3 s, UI) ──CountdownDone(T0)──► RECORDING ──Stop──► STOPPING ──► ENDED
                                                                                       │
TakeFinisher: TakeTimeline.align(audioAnchors, videoFrame0Ns, keyframes, T0) ─► Cut(videoStartUs, audioSkipFrames)
              VideoMuxer.mux(video from keyframe, audio skipped) ; WavTrimmer.cut(WAV, audioSkipFrames)
```
- `VideoTake` gets a `COUNTDOWN` phase and `Event.CountdownDone(t0Nanos)` / `Event.Cancel`. RECORDING only when both sides run and the countdown is done.
- `video/TakeTimeline.kt` (new, pure): audio frame 0 time = anchorNs - anchorFrame / rate; video frame 0 time from the matched sensor timestamp; picks the keyframe <= T0 (or the first frame with no countdown) and returns `videoStartUs` and `audioSkipFrames` (negative = pad silence, already supported by `VideoMuxer`).
- `video/SurfaceVideoEncoder.kt` (new, replaces the CameraX `Recorder`): a `VideoOutput` whose surface feeds MediaCodec H.264 (1080p30, 1 s GOP, bitrate as today's files); an encoder thread writes the camera file with MediaMuxer; records frame 0's BOOTTIME time; `requestKeyFrame()` at "0"; start/stop/finalize and errors reported like `VideoRecordEvent` today (Start, Finalize with saved/error). Restricted CameraX types stay inside this class.
- `VideoMuxer` takes `videoStartUs`: `seekTo(SEEK_TO_PREVIOUS_SYNC)` and subtracts it from every video PTS.
- `storage/WavTrimmer.kt` (new): copy from a frame offset with a fresh header into a pending MediaStore item in `Recordings/UsbCapture/Video`, publish, delete the uncut original.

## Related code files
- Create: `video/TakeTimeline.kt`, `video/CameraFrameClock.kt` (sensor timestamp ring + source), `audio/AudioClock.kt` (anchors), `storage/WavTrimmer.kt`, `ui/VideoTakeRunner.kt` (countdown + clock collection, split from `VideoViewModel`), `scripts/measure-av-sync.py`, `scripts/test_measure_av_sync.py`; tests `TakeTimelineTest`, `WavTrimmerTest` (header math), `VideoTakeTest` additions.
- Modify: `video/VideoTake.kt`, `video/VideoMuxer.kt`, `video/TakeFinisher.kt`, `video/TakeReport.kt`, `video/CameraController.kt`, `audio/UsbCaptureEngine.kt`, `audio/CaptureEvent.kt`, `service/CaptureService.kt` (already 233 lines: only pass the clock through), `ui/VideoViewModel.kt`, `ui/VideoScreen.kt`, `ui/VideoOverlays.kt` (countdown numerals, countdown toggle), `ui/RecorderSettings.kt` (countdown setting).
- Delete: `AUDIO_LEAD_US`.

## Implementation steps
0. Spikes done (report above). Remove `SyncSpikeLog`, `EncoderSpike`, the spike flag and spike log lines when the real classes land.
1. **Spike (gate, done).** Temporary debug logging on a 10 s take:
   a. `getTimestamp(BOOTTIME)` on the USB `AudioRecord`: success, frame/time pairs plausible.
   b. `Camera2Interop` callback on `VideoCapture.Builder` delivers `SENSOR_TIMESTAMP`s; log the timestamp source.
   c. The camera file's first sample times (MediaExtractor) versus the logged sensor timestamps: find how to identify the file's frame 0 reliably (interval matching, or the timestamps CameraX writes). Write the result to `plans/reports/`.
   Gate: if b or c cannot identify frame 0 to within one frame, stop and report; the options are a constant correction from claps, or a Camera2 + MediaCodec pipeline (a new plan).
2. `TakeTimeline` + tests (anchors, rate, keyframe pick, countdown off, audio starting after video, missing data).
3. Audio clock: anchors in the engine, carried in `CaptureStatus` to the take; ppm in `av_clock`.
4. `SurfaceVideoEncoder` replacing the `Recorder` (video only, rotation hint, file in app-private storage as today), frame-0 time and keyframe request; `CameraFrameClock` kept only if still useful for diagnostics, else removed.
5. `VideoTake` countdown phase + cancel; tests.
6. `VideoMuxer` video start; `TakeFinisher` wires the timeline; `WavTrimmer` copy-then-swap; report says "synced" or "not synced".
7. UI: countdown numerals over the preview, timer from T0, the 3 s / Off toggle; Stop during the countdown cancels.
8. `scripts/measure-av-sync.py` + tests: audio onset of claps from the MP4's track, motion per frame from ffmpeg, frames around each clap saved as a contact sheet so the hands-meet frame is checked by eye.
9. Device: five clap takes (countdown on), two with it off, one 10-minute take; residual and ppm into `plans/reports/`. Lip-sync check by the user on one take.
10. Docs: changelog, roadmap, system-architecture, this file.

## Todo list
- [x] Spike: audio timestamps, sensor timestamps, frame-0 identification; report `plans/reports/spike-261204-0945-av-sync-timestamps.md`. Gate: CameraX gives frame 0 to ±1 frame only; user to choose A (CameraX, stop-call rule) or B (own encoder via VideoOutput)
- [x] TakeTimeline + tests
- [x] Audio clock anchors (capture-thread safe) + `av_clock` event
- [x] SurfaceVideoEncoder (own H.264 encoder behind VideoOutput) replacing the CameraX Recorder; spike code removed
- [x] Countdown phase and cancel in VideoTake + tests
- [x] Sound placed by its lead in frames (the file already starts at the "0" keyframe, so no video cut), WAV aligned by copy-then-swap (`TakeWavAligner`), report says "not synced" when the clocks are missing
- [x] Countdown UI (numerals, "3s/Off" toggle, timer from the first video frame) and setting
- [ ] measure-av-sync.py + tests
- [ ] Device check of the new pipeline (done 2026-12-04: countdown on `261204-101734` lead 3040.96 ms; countdown off `261204-102219` lead -1.69 ms; cancel `261204-102325` leaves no files), then the clap measurement report. Code review: `plans/reports/code-reviewer-261204-1015-phase-15-av-sync.md`; highs and mediums fixed, lows open (stop drops the last encoder frames; a take cancelled by closing the app keeps its warm-up WAV; aligner restore edge cases; encoder runs while the tab is open) (clap takes, countdown off, 10 minutes)
- [ ] Docs

## Success criteria
- Clap residual within ±20 ms on every take (mean of the claps in a take; one video frame is 33 ms, so a single clap is read to ±1 frame).
- No growing offset over 10 minutes (ppm logged; residual at the end within ±20 ms or a documented follow-up).
- Cancelled countdown leaves no files; a take without alignment data still saves and says "not synced".
- Build, all JVM tests, lint pass.

## Risk assessment
- Own encoder: encoder errors, thermal throttling and surface loss must end the take cleanly (finalize the file, report). Restricted CameraX API may break on a CameraX upgrade: pinned to 1.3.4, one class, covered by a device check after any upgrade.
- USB `getTimestamp` unsupported: estimate audio frame 0 from the first read's return time minus the buffer length (less precise; measured against claps).
- Keyframe interval differs by lens or phone: the cut uses the file's actual sync samples, never an assumed 1 s.
- Head of the MP4: starts on the keyframe requested at "0" (~2-3 frames before it).
- WAV cut needs free space for a second copy for a moment; the original stays if it fails.
- Dropped capture blocks shift the sound after the drop; already reported as an incomplete take.

## Security considerations
None new: no new permissions, files stay in the app's MediaStore folders.

## Next steps
Phase 16 (rename, mux retry, thermal/space, long-take report). Resampling for drift only if step 9 shows it is needed.

## Unresolved questions
- Whether the first 0-1 s of countdown in the MP4 is acceptable or the user prefers to trim it later in an editor (exact trim = re-encode).
