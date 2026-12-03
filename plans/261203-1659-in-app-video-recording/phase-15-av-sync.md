# Phase 15: A/V sync - measure and correct the offset

## Context links
- [plan.md](plan.md), `docs/device-test-protocol.md`, `scripts/analyze-wav.py`

## Overview
Priority: high | Status: Not started
Prove the computed offset by measurement and add a manual correction if a constant residual remains.

## Key insights
- The agent cannot see or hear the result; measure with a clap or a slate: find the transient in the MP4's audio and the first frame where the hands meet (ffmpeg frame extraction + frame-difference script).
- Target: |residual| <= 20 ms, constant across takes and over a 10-minute take (no drift: both clocks are on BOOTTIME and the Scarlett clock drives the audio).
- `SENSOR_INFO_TIMESTAMP_SOURCE` must be REALTIME for sensor timestamps to compare with BOOTTIME; read it and log it.

## Requirements
- Functional: `scripts/measure-av-sync.py` (ffmpeg + numpy-free analysis) prints audio transient time, visual event time, residual; an in-app "Sync offset (ms)" setting applied at mux time.
- Non-functional: script has unit tests with generated media like `test_analyze_wav.py`.

## Architecture
Offset used by `VideoMuxer` = computed (timestamps) + user correction. Both logged as a structured `UsbCapture` event (`av_offset computed_ms=.. user_ms=..`).

## Related code files
- Create: `scripts/measure-av-sync.py`, `scripts/test_measure_av_sync.py`
- Modify: `video/VideoMuxer.kt`, `ui/RecorderSettings.kt`, `ui/VideoScreen.kt`

## Implementation steps
1. Log timestamp source and computed offset.
2. Measurement script + tests.
3. Five clap takes (short) and one 10-minute take; record residuals in `plans/reports/`.
4. If constant: set default correction; if drifting: stop and report (reopen the Camera2 alternative).

## Todo list
- [ ] Capture the timestamps (moved from phase 13): first video frame sensor timestamp (Camera2Interop session capture callback) and `AudioRecord.getTimestamp(TIMEBASE_BOOTTIME)` frame/time pairs, read off the capture thread
- [ ] Timestamp source logged
- [ ] measure-av-sync.py + tests
- [ ] Measurement report
- [ ] Correction setting (only if needed)

## Success criteria
Report shows residual within +/-20 ms on all takes and no drift over 10 minutes.

## Risk assessment
Drift or variable offset means CameraX hides too much; the fallback is a Camera2 + MediaCodec pipeline (a new plan, not this phase).

## Security considerations
None beyond existing.

## Next steps
Phase 16.
