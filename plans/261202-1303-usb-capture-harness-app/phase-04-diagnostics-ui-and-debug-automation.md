# Phase 04: Diagnostics UI and debug automation

## Context Links
- [plan.md](plan.md), `docs/device-test-protocol.md` (Matrix)

## Overview
- Priority: P1
- Status: Code complete (2026-12-02), device check pending. Compiles, 62 JVM tests and lint pass; independently reviewed, all 9 findings fixed (`plans/reports/code-reviewer-261202-1422-GH-04-phase-04-diagnostics-ui.md`). Never run on a phone.
- One screen that drives a capture and shows requested against reported values, plus a debug-only way to run a capture from `adb` so the measurement matrix can be automated.

## Key Insights
- Status and metrics come from the process-scoped `CaptureState` flows, not from the service instance; bind to `CaptureService` only to call `startCapture`/`stopCapture`/`usbInputs`.
- Request `POST_NOTIFICATIONS` before the first start: without it the notification, and with it the Stop action, is not shown once the activity is gone.
- `CaptureStatus` keeps `stopCause`, `error`, `warning` and `stopTimedOut` apart; show each, and treat the file as final only in phase `FINISHED`.
- The value of this screen is the comparison: requested rate/source against what `AudioRecord` and routing report. Never label a requested value as measured.
- The app cannot read the HAL format; the screen should say so and point to `dumpsys`.

## Requirements
- Functional: runtime permission flow (`RECORD_AUDIO`, `POST_NOTIFICATIONS`); USB device picker with advertised capabilities; rate picker (44.1/48/96/192 kHz); source picker (auto, UNPROCESSED, VOICE_RECOGNITION, MIC); start/stop; live panel with routed device, reported rate/channels, source used, per-channel peak dBFS, clip count, dropped blocks, elapsed time, file path.
- Debug automation: `adb shell am start -n com.androidrecorder.capture/.MainActivity --ez autostart true --ei rate 48000 --es source unprocessed --ei seconds 10` starts a timed capture (optional `--ei deviceId <id>`). Honoured only when `BuildConfig.DEBUG`. The request waits up to 10 s for the app to be in the foreground, the permission, the service and the USB input, then is dropped with the reason on screen and in logcat. `seconds` counts from `capture_started`; the service enforces it.
- Non-functional: plain Material 3, no navigation library, no theming work.

## Architecture
`DiagnosticsViewModel` binds to `CaptureService`, merges device list and service state into one UI state. `DiagnosticsScreen` is stateless Compose.

## Related Code Files
- Create: `ui/DiagnosticsScreen.kt`, `ui/DiagnosticsViewModel.kt`, `ui/DiagnosticsUiState.kt`, `ui/AutostartRequest.kt`
- Modify: `MainActivity.kt`

## Implementation Steps
1. UI state model and ViewModel with service binding.
2. Permission requests with a clear denied state.
3. Device, rate and source pickers; disable start when no USB input is present.
4. Live metrics panel with the device-side format from `DeviceFormat`; a `RoutingChanged` with `matchesRequested=false` shown as an error banner that clears when routing matches again.
5. `AutostartRequest`: parse and validate intent extras (whitelisted rates and sources, 1-600 s); ignore entirely in release builds.
6. `assembleDebug`, `testDebugUnitTest` (extras parsing), `lintDebug`.
7. With a device: run one capture from the UI and one from the `adb` intent.

## Todo List
- [x] UI state and ViewModel
- [x] Permission flow
- [x] Pickers
- [x] Live metrics and mismatch banner
- [x] Debug autostart with validation
- [x] Build, tests, lint green
- [ ] Device check from UI and from adb (needs the phone)

## Success Criteria
A tester can run every case in the protocol matrix from the screen; the agent can run them through `adb` on a debug build.

## Risk Assessment
- Autostart reaching release builds: gate on `BuildConfig.DEBUG` and add a unit test for the release branch of the parser.
- Autostart racing the permission dialog: only start after permissions are granted.

## Security Considerations
`MainActivity` is exported as the launcher, so untrusted apps can send it extras. Validation plus the debug gate prevents another app from triggering a recording in release.

## Next Steps
Phase 05 measurement.
