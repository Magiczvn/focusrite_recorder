# Phase 09: Recorder screen

## Context Links
- [plan.md](plan.md), `ui/DiagnosticsScreen.kt`, `ui/CaptureStatusPanel.kt`, `ui/DiagnosticsViewModel.kt`

## Overview
- Priority: P1. Status: Complete (2026-12-03). 103 JVM tests, lint clean, device check passed (clip latch verified by tests only; the device run did not reach full scale).
- A main screen for recording: a large Record/Stop button, elapsed time, two level meters (Mic, Inst) with peak hold and clip indicators, input status, and a hint for gain staging. The diagnostics screen moves behind a menu.

## Key Insights
- At 16-bit, gain staging matters: peaks should reach about -10 to -6 dBFS. The meter should show that target zone.
- The metrics already exist (`CaptureMetrics`, polled every 100 ms). Peak hold and clip latch are UI state, not capture state.
- The guarantees from the diagnostics screen must stay visible: routing mismatch, device lost, file not final.

## Requirements
- One-tap record with the settings saved last time: output mode, part length, rate fixed at 48 kHz, source UNPROCESSED (falling back to VOICE_RECOGNITION).
- Meters show dBFS from -60 to 0, a target band from -12 to -6, peak hold for 2 s, and a clip latch until tapped.
- Warnings when no USB input is attached, when the route mismatches and when the device is lost, in plain language.
- Settings persisted with DataStore or SharedPreferences (no new dependency if SharedPreferences is enough).
- Simple navigation between Recorder, Recordings (phase 10) and Diagnostics.

## Architecture
- `RecorderViewModel` reuses the service binding and `CaptureState`; the shared parts are factored out of `DiagnosticsViewModel` rather than copied.
- `LevelMeterBar` composable; `MeterState` reducer (peak hold, clip latch), which is pure and tested.

## As built
- `CaptureConnection` holds the service binding and USB input list for both ViewModels; `DiagnosticsViewModel` uses it unchanged in behaviour.
- Source: the recorder uses AUTO, which now tries UNPROCESSED first and falls back to VOICE_RECOGNITION if the record cannot be built (`CaptureRecordFactory.candidateSources`). The old AUTO trusted `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`, which the S22 reports false although UNPROCESSED works (Phase 05).
- Settings: SharedPreferences (`RecorderSettingsStore`) with a pure `decode` that falls back to defaults.
- Elapsed time is derived from frames written, so it matches the file.

## Related Code Files
- Create: `ui/RecorderScreen.kt`, `ui/RecorderViewModel.kt`, `ui/LevelMeterBar.kt`, `ui/MeterState.kt`, `ui/AppNavigation.kt`, settings store
- Modify: `MainActivity.kt`, `DiagnosticsViewModel.kt` (extract the shared binding), strings
- Tests: `MeterStateTest`, settings round-trip

## Implementation Steps
1. Extract the shared service binding and device-watch code.
2. `MeterState` with tests.
3. Recorder screen and navigation.
4. Settings persistence.
5. Device check: record, watch the meters, pull the cable, and check that the warnings are clear.

## Todo List
- [x] Shared binding extracted (no behaviour change)
- [x] MeterState (tests)
- [x] Recorder screen and navigation
- [x] Settings persisted
- [x] Device check (2026-12-03: one tap from launch, `sourceUsed=UNPROCESSED`, Inst meter followed the signal up to -17 dBFS, unplug stopped on ROUTE_MISMATCH with a plain message and a final 16-bit file)
- [x] Docs updated

## Success Criteria
- A capture is one tap from launch; meters track the signal; a clip latches; unplugging shows a clear message and a final file.

## Risk Assessment
- Compose recomposition at 10 Hz for two meters is cheap; keep the meters out of the large status tree.

## Security Considerations
None new. Autostart stays debug-only.

## Next Steps
Phase 10 adds the Recordings tab.
