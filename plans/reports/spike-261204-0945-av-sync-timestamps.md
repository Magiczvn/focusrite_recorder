# Spike: A/V sync timestamps (Phase 15 step 1)

Date: 2026-12-04 | Device: S22 Ultra (SM-S908E), Scarlett Solo 4th Gen, back camera, 1080p30 | Build: feat/ui-redesign + spike logging (uncommitted)

Takes: `261204-093458` (11 s), `261204-093818` (8 s), `261204-093834` (8 s). Raw logs: `adb logcat -s UsbCapture:*` (events `audio_clock`, `camera_bound`, `spike_*`).

## Results

| Question | Answer | Evidence |
|---|---|---|
| a. `AudioRecord.getTimestamp(BOOTTIME)` on USB | Yes, SUCCESS at start (after the first block) and at stop | `audio_clock status=0`, framePosition 1920 = frames read |
| b. Sensor timestamps through `Camera2Interop` on `VideoCapture.Builder` | Yes, every frame, 33 321-33 322 us apart | `spike_sensor` 255/248/338 frames |
| Timestamp source | REALTIME (1): sensor and audio share BOOTTIME | `camera_bound timestampSource=1` |
| c. Identify the camera file's frame 0 | Not exactly. File times start at 0 (rebased, 90 kHz timescale); the camera runs at a steady 30 fps, so interval matching fits every offset (max error 6 us for any shift) | `spike_file firstUs=0`, deltas 33311/33322 = 2998/2999 ticks |

### Bracketing frame 0 by the stop call
Rule: the file's last frame is the last sensor frame before `Recording.stop()` was called; frame 0 = that minus (file frames - 1).

| Take | File frames | Sensor frames | Frame 0 | Frame 0 after start call | Next frame after stop call | Audio frame 0 after video frame 0 |
|---|---|---|---|---|---|---|
| 093818 | 245 | 255 | j7 | 225 ms | 3.2 ms | 308.7 ms |
| 093834 | 238 | 248 | j7 | 210 ms | 11.7 ms | 334.3 ms |
| 093458 | 328 | 338 | j7 (same split assumed; stop call not logged) | - | - | 335 ms |

Cross-check: `VideoRecordEvent.Status` arrives at frame-0 time + k x 33.3 ms + ~78 ms for frame 0 = j7, a plausible encode lag; frame 0 = j1 would need ~280 ms.

The rule fails by one frame (33 ms) when CameraX applies the stop a few ms after the call and a frame starts in between (take 093818: only 3.2 ms margin). So CameraX gives frame 0 to +/-1 frame, not exactly.

### What the current MP4s do
The sound starts 309-335 ms after the first video frame, but the mux puts both at 0: the sound in every MP4 so far plays ~0.3 s early. The USB stream delivers its first frame ~0.55 s after `startRecording`, the main cause of the 0.58 s length difference seen in phase 14.

### Audio rate against BOOTTIME
093458: 47 998.7 Hz (-27 ppm); 093818: 47 999.5 Hz (-9 ppm); 093834: 47 988.4 Hz (-241 ppm). The "end" reading is taken after the read loop exits and may be stale; the outlier needs readings during the take before any drift conclusion. -27 ppm would be 16 ms over 10 minutes.

## Gate decision (needs the user)
| Option | Precision | Cost / risk |
|---|---|---|
| A. Keep CameraX Recorder; frame 0 from the stop-call rule; MP4 cut at the keyframe before "0" | +/-1 frame (33 ms) at worst, usually exact; can exceed the 20 ms target | Small; relies on CameraX internal timing; 0-1 s countdown at the MP4 head |
| B. Own encoder: a `VideoOutput` given to `VideoCapture` hands the app the camera surface; MediaCodec H.264 + MediaMuxer write the camera file with sensor timestamps | Exact: every frame's time is known; a sync frame can be requested at "0", so the MP4 starts exactly at "0" | Replaces the CameraX Recorder (encoder, bitrate, rotation, finalize on errors); `VideoOutput` default methods use restricted CameraX types, so a mini-spike must prove 1080p and timestamps first |

Recommendation: B, after a mini-spike (one take: surface size, encoder PTS = sensor timestamps). Fall back to A if `VideoCapture` will not size the surface for a custom `VideoOutput`.

## Unresolved questions
- Is the -241 ppm audio reading real? Add mid-take clock readings.
- Option B: does `VideoCapture` pick 1080p for a custom `VideoOutput` without a `MediaSpec`?

## Mini-spike B: own encoder behind a `VideoOutput` (2026-12-04 10:00)
User chose B. `EncoderSpike` (a `VideoOutput` giving CameraX a MediaCodec H.264 input surface) bound with the preview, back camera, no file written.

| Check | Result |
|---|---|
| Surface size | 4000x3000 with only a `MediaSpec` FHD; 1920x1080 once `VideoCapture.Builder.setResolutionSelector` asks 16:9, 1920x1080, closest lower then higher. Preview unaffected |
| Timebase | `UPTIME`, 30 fps |
| Encoder PTS vs sensor timestamp | PTS = sensor - (elapsedRealtimeNanos - nanoTime): 7 us apart on frame 0; same frame-to-frame pattern (a 66.7 ms first gap in both) |
| Keyframe on request (`PARAMETER_KEY_REQUEST_SYNC_FRAME`) | Honoured: keyframes 54-88 ms before the request time (frames already in the pipeline), then the 1 s interval restarts |

Conclusion: B gives every frame's BOOTTIME time exactly and lets the take start on a keyframe requested at "0" (lands within ~3 frames before it). Restricted CameraX types used: `ConstantObservable`, `Observable`, `Timebase` (lint `RestrictedApi`; pinned to CameraX 1.3.4, isolated in one class).
