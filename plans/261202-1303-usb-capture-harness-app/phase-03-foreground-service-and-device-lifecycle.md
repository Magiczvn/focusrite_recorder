# Phase 03: Foreground service and device lifecycle

## Context Links
- [plan.md](plan.md), `docs/system-architecture.md` (Key behaviours, Observability)

## Overview
- Priority: P0
- Status: Code complete (2026-12-02), device check pending. Compiles, 36 JVM tests and lint pass; independently reviewed with 8 of 10 findings fixed (`plans/reports/code-reviewer-261202-1406-GH-03-phase-03-capture-service.md`). The service has never run on a phone.
- `CaptureService` owns the engine so capture survives the screen turning off, and reacts to the interface being unplugged.

## Key Insights
- From the Phase 02 review (`plans/reports/code-reviewer-261202-1351-GH-02-phase-02-capture-core.md`): `UsbCaptureEngine.stop()` does not interrupt a blocked read, so always confirm with `join(timeout)` and never start a new capture or treat the file as final when it returns false. Decide here whether losing the requested route stops the capture or only marks it.
- A `microphone` foreground service can only be started while the app is in the foreground and `RECORD_AUDIO` is granted (Android 14+). Start it from the activity, never from a background trigger.
- One UI's battery optimisation can still stop the service; the harness reports this rather than trying to defeat it.

## Requirements
- Functional: start/stop capture; ongoing notification with a stop action; stop cleanly on device detach or `ERROR_DEAD_OBJECT`; expose state (`Idle`, `Recording`, `Stopped(reason)`) and live metrics as `StateFlow`.
- Non-functional: no leaked `AudioRecord` or threads on any stop path; structured logcat events under the tag `UsbCapture`.

## Architecture
`CaptureService` (started + bound) holds `UsbCaptureEngine`, `WavFloatWriter`, `RecordingStore`. State is published through the process-scoped `CaptureState` object, so a result survives the service instance; the binder is for commands only. `AudioDeviceCallback` registered while recording.

## Related Code Files
- Create: `service/CaptureService.kt`, `service/CaptureState.kt`, `service/CaptureNotification.kt`, `audio/CaptureLog.kt`
- Modify: `AndroidManifest.xml` (service with `foregroundServiceType="microphone"`)

## Implementation Steps
1. `CaptureState` and metrics model (requested vs reported rate/channels/source, routed device, peaks, dropped blocks, frames written).
2. Notification channel and ongoing notification with a stop `PendingIntent` (immutable).
3. `CaptureService`: `startForeground` with the microphone type before touching `AudioRecord`; start/stop commands; binder exposing the state flow.
4. Device detach handling through `AudioDeviceCallback`; map engine events to state and to `CaptureLog` lines.
5. Guarantee finalisation: every stop path closes the writer and releases the record.
6. `assembleDebug`, `testDebugUnitTest`, `lintDebug`.
7. With a device: start, lock the screen for 2 minutes, stop; pull the file and run the analyzer.

## Todo List
- [x] State and metrics model
- [x] Notification
- [x] Service start/stop and binding
- [x] Detach and dead-object handling
- [x] Structured log events
- [x] Build, tests, lint green
- [ ] Device check: screen-off capture produces a valid file (needs the phone)

## Success Criteria
Capture continues with the screen off; unplugging mid-capture yields either `device_lost` or `stop_requested cause=DEVICE_DETACHED|ROUTE_MISMATCH`, and a file with `header_ok=yes`. Which of the two appears depends on One UI and is recorded in Phase 05.

## Risk Assessment
- Foreground-service start restrictions throwing `ForegroundServiceStartNotAllowedException` or `SecurityException`: catch, report in the UI, do not retry in a loop.
- Service killed by the system: file remains readable through the periodic header rewrite.

## Security Considerations
Service is not exported. `PendingIntent`s are immutable and explicit.

## Next Steps
Phase 04 UI.
