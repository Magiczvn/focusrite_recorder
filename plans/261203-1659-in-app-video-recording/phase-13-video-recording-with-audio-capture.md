# Phase 13: Video-only recording started with the audio capture

## Context links
- [plan.md](plan.md), `service/CaptureService.kt`, `audio/UsbCaptureEngine.kt`, `storage/RecordingStore.kt`

## Overview
Priority: high | Status: Code complete 2026-12-03 (build, 148 JVM tests, lint pass); Complete 2026-12-03 (device check passed)
One Record button on the Video tab starts the existing USB audio capture and a CameraX video-only recording; Stop ends both. Output of this phase: a silent MP4 in a pending MediaStore item plus the usual WAV.

## Key insights
- Start order: audio first (it already handles routing, fallback and refusal), video once `CaptureStatus` reaches RECORDING. A refused or rerouted audio start aborts the video start: never film with built-in-mic audio.
- Both streams stop on any of: Stop, USB detach, routing change, app leaving the foreground, camera error. One `TakeEnd` reason for the whole take.
- The take's WAV goes to `Recordings/UsbCapture/Video/`, never the audio folder, so it stays out of the Audio list; needs a target-folder parameter on `RecordingStore`/`CaptureSessionFiles` (default unchanged).
- `CaptureService.kt` is already 232 lines: put video coordination in a new `video/VideoTake.kt`, not in the service.

## Requirements
- Functional: start/stop both; the take's name dialog (existing `NameDialog`) names both files; status shows recording time and dropped blocks as on the Record tab.
- Non-functional: no work added to the capture thread; video writes to `Movies/UsbCapture` via MediaStore pending items.

## Architecture
`VideoViewModel` -> `VideoTake` (state machine IDLE/STARTING/RECORDING/STOPPING/FINISHED/FAILED) -> `CaptureService.startCapture` + `Recorder.prepareRecording(MediaStoreOutputOptions).start()`. Records the timestamps Phase 15 needs: camera sensor timestamp of the first frame (Camera2Interop session capture callback) and `AudioRecord.getTimestamp(TIMEBASE_BOOTTIME)` frame/time pairs.

## Related code files
- Create: `video/VideoTake.kt`, `video/VideoTimestamps.kt`, `storage/VideoStore.kt`
- Modify: `storage/RecordingStore.kt`, `service/CaptureSessionFiles.kt` (target folder), `ui/VideoViewModel.kt`, `ui/VideoScreen.kt`, `audio/UsbCaptureEngine.kt` (expose a timestamp sample taken off the capture thread, e.g. from the meter/status tick)

## Implementation steps
1. `VideoStore`: pending MediaStore item in `Movies/UsbCapture`, finalise or delete.
2. `VideoTake` state machine with the stop rules above; unit-test transitions on the JVM.
3. Timestamp capture (first video frame, audio timestamp pairs) into `VideoTimestamps`.
4. UI: record button, timer, stop reasons via existing message style.
5. Lifecycle: `ON_STOP` of the activity ends the take.

## Todo list
- [x] VideoStore: CameraX `MediaStoreOutputOptions` in `Movies/UsbCapture`, `<take>.mp4`; CameraX itself inserts it pending and publishes it on finalize
- [x] WAV folder: `TakeName(session, TakeFolder)` passed to `CaptureService.startCapture`; video takes write to `Recordings/UsbCapture/Video/`; `CaptureStatus.take` tells the Video tab its own take and keeps the Record tab from toasting or naming it
- [x] VideoTake state machine (pure reducer returning effects) + 10 JVM tests: audio first, video only once audio records routed to USB, any side ending stops the other, a real problem during a stop is kept, stop before the camera starts stops only the audio
- [ ] Timestamp capture: moved to phase 15, where the offset is measured and used (YAGNI until the mux in phase 14 needs a number; phase 14 starts with offset 0)
- [x] UI: record button, timer from the audio frames, status line, toast at the end; lens switch hidden during a take; orientation held during a take (a rotation would recreate the activity and close the camera)
- [x] Lifecycle: `ON_STOP` and closing the tab end the take before the camera is unbound
- [ ] Name dialog for video takes: moved to phase 16 (rename must cover the MP4 and the WAV together, which needs `VideoRepository`)
- [x] Device check on the S22 (2026-12-03):
  - 1-minute take `261203-194806`: clean end, toast, no name dialog. MP4 in `Movies/UsbCapture`: H.264 1920x1080 ~30 fps, display matrix -90 (plays portrait), video stream only, 69.70 s, 148 MB (~17 Mb/s). WAV in `Recordings/UsbCapture/Video`: 16-bit grid, header consistent, 69.12 s, 0 dropped blocks.
  - Closing the tab and Home mid-take stop both and keep both files (problem "the Video tab was closed" / "the app left the screen"); the camera and the foreground service are released.
  - Stop from the notification stops both. It was first reported as "the audio capture ended"; fixed: a USER stop seen in `CaptureStatus` is the take's Stop.
  - The Audio library lists none of the five video WAVs.
- [x] USB unplug mid-take (`261203-195903`): `stop_requested cause=DEVICE_DETACHED` ends the audio, the camera recording finalises at once; WAV 18.44 s, 16-bit, header consistent, peak -54.6 dBFS (no built-in mic tail); MP4 18.99 s. The take's reason reused the Record tab's sentence ("... Saved 1 file in Recordings/UsbCapture."), wrong folder for a video take; fixed: the Video tab now takes only the stop reason (`RecorderUiState.stopReason`).

## Success criteria
Both files exist and every stop reason ends both streams. Measured: the MP4 (69.70 s) is 0.58 s longer than the WAV (69.12 s) although the audio starts first; the capture delivered 0.95 s fewer frames than its wall-clock run (70.07 s). The offset is for phase 15 to measure from timestamps, not from durations.

## Risk assessment
- CameraX start latency (~300-800 ms) leaves audio before the first frame: handled by the offset in Phase 14/15, not by delaying audio.
- Camera errors mid-take (thermal, another app): treat as a stop cause, keep the files.

## Security considerations
Pending items are invisible to other apps until finalised; a crash leaves them pending and MediaStore cleans them up.

## Next steps
Phase 14.
