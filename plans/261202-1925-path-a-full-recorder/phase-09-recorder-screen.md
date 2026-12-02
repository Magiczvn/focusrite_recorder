# Phase 09: Recorder screen

## Context Links
- [plan.md](plan.md), `ui/DiagnosticsScreen.kt`, `ui/CaptureStatusPanel.kt`, `ui/DiagnosticsViewModel.kt`

## Overview
- Priority: P1. Status: Not started.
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
- [ ] Shared binding extracted (no behaviour change)
- [ ] MeterState (tests)
- [ ] Recorder screen and navigation
- [ ] Settings persisted
- [ ] Device check
- [ ] Docs updated

## Success Criteria
- A capture is one tap from launch; meters track the signal; a clip latches; unplugging shows a clear message and a final file.

## Risk Assessment
- Compose recomposition at 10 Hz for two meters is cheap; keep the meters out of the large status tree.

## Security Considerations
None new. Autostart stays debug-only.

## Next Steps
Phase 10 adds the Recordings tab.
