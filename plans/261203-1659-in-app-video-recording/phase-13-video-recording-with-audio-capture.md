# Phase 13: Video-only recording started with the audio capture

## Context links
- [plan.md](plan.md), `service/CaptureService.kt`, `audio/UsbCaptureEngine.kt`, `storage/RecordingStore.kt`

## Overview
Priority: high | Status: Not started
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
- [ ] VideoStore with pending items
- [ ] VideoTake state machine + tests
- [ ] Timestamp capture
- [ ] UI and lifecycle stop
- [ ] Device check: 1 min take -> silent MP4 + WAV; unplug mid-take stops both; refusing audio never starts video

## Success criteria
Both files exist with matching durations within 0.1 s; every stop reason ends both streams.

## Risk assessment
- CameraX start latency (~300-800 ms) leaves audio before the first frame: handled by the offset in Phase 14/15, not by delaying audio.
- Camera errors mid-take (thermal, another app): treat as a stop cause, keep the files.

## Security considerations
Pending items are invisible to other apps until finalised; a crash leaves them pending and MediaStore cleans them up.

## Next steps
Phase 14.
