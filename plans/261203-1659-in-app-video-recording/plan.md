# Plan: In-app video with Scarlett audio (Milestone 3)

Created: 2026-12-03 | Status: Approved 2026-12-03; phases 12-14 complete; phase 15 code complete and device-checked (clap measurement open); phase 16 in progress

## Goal

Film video in Magicz Recorder with the sound taken from the Scarlett Solo through the existing Path A capture (UNPROCESSED, 16-bit/48 kHz, two channels). Output: one MP4 (H.264/HEVC + AAC) ready to share, plus the lossless WAV of the same take for editing.

## Why in-app

- The stock camera and CameraX's own audio cannot pick UNPROCESSED or prove the USB route; Samsung's recorder already showed DC removal, mono downmix and AAC.
- A second app cannot record while ours captures (One UI refuses the second recorder, measured 2026-12-03), so "camera app + our WAV" is not an option.

## Decisions carried in (change these before Phase 01 if you disagree)

| Decision | Chosen | Alternative | Why |
|---|---|---|---|
| Video pipeline | CameraX `VideoCapture` + `Recorder`, audio disabled | Camera2 + MediaCodec + live MediaMuxer | Far less code; Camera2 only if Phase 04 shows CameraX sync drift we cannot correct |
| Audio path | Existing `UsbCaptureEngine` + `WavWriter`, unchanged | CameraX audio | Keeps every capture invariant and the routing checks |
| Mux timing | After stop: WAV to AAC, then remux with the video track | Live muxing while filming | No encoder on the capture path; a failed mux still leaves video + WAV on disk |
| Sync | Offset from camera sensor timestamps vs `AudioRecord.getTimestamp(BOOTTIME)`, verified by clap test, manual nudge as fallback | Clap detection in the file | Deterministic; clap test measures the residual |
| Backgrounding | Video needs the app visible; leaving the app stops the take (both streams) and saves what was recorded | Camera foreground service type | Camera in background needs `FOREGROUND_SERVICE_CAMERA` and a started-while-visible service; YAGNI for v1 |
| Separation from audio recording | Own Video tab (not a mode of Record); files in `Movies/UsbCapture` (MP4) and `Recordings/UsbCapture/Video` (kept WAV); Library splits Audio and Video sections, an audio take never lists a video's WAV | One list mixing both | User decision 2026-12-03. The Audio query matches `Recordings/UsbCapture/` exactly, so the subfolder stays out of it with no change |
| Channels in MP4 | Stereo: L = Input 1 (Inst), R = Input 2 (Mic) | Mono mix | Same as the WAV; editors can split |

## Phases

| # | Phase | Status | File |
|---|---|---|---|
| 12 | CameraX setup, permission, Video tab with preview | Complete (2026-12-03) | [phase-12](phase-12-camerax-setup-and-preview.md) |
| 13 | Video-only recording started with the audio capture | Complete (2026-12-03) | [phase-13](phase-13-video-recording-with-audio-capture.md) |
| 14 | Mux: WAV to AAC and remux into the final MP4 | Complete (2026-12-03) | [phase-14](phase-14-aac-encode-and-mux.md) |
| 15 | A/V sync: 3-2-1 countdown, timestamp alignment, measurement | Code complete 2026-12-04, device-checked; clap measurement open | [phase-15](phase-15-av-sync.md) |
| 16 | Library Video section, failure handling, device tests | In progress (Library video section and delete done) | [phase-16](phase-16-library-and-hardening.md) |

Sequential. Phase 15 (redesigned 2026-12-04 with the user's countdown idea) cuts the MP4 at a keyframe near the end of the countdown and the sound and WAV at the matching sample; its spike decides whether CameraX exposes enough timing, otherwise a clap-measured constant or a Camera2 pipeline (new plan).

## Key dependencies and risks

- CameraX must build against `compileSdk 34`. Pin `1.3.4`; newer lines may need SDK 35 and a full AGP/AndroidX raise (see `CLAUDE.md` Toolchain). The AAR metadata check fails the build if the pin is wrong.
- Thermal and storage: 4K/60 plus WAV on a long take. Default 1080p/30 H.264; cap and warn on low space.
- The Scarlett playback fault (`CLAUDE.md`) is unaffected: nothing here plays to the interface.

## Verification per phase

`assembleDebug`, `testDebugUnitTest`, `lintDebug` pass, then the device check listed in each phase on the S22 with the Scarlett (phantom off). A phase verified only by compilation is reported as such.

## References

- `CLAUDE.md`, `docs/system-architecture.md`, `docs/code-standards.md`, `docs/device-test-protocol.md`
- Milestone 2: `plans/261202-1925-path-a-full-recorder/plan.md`
