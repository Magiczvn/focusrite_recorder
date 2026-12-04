# Phase 01: settings screen and input choice

Priority: high. Status: in progress.

## Design
- `InputChoice { INST(0), MIC(1), BOTH(null) }` in `RecorderSettings`, stored in SharedPreferences (`input`); unknown values fall back to BOTH.
- `OutputMode` gains `INST` and `MIC` (one mono file, suffix `inst` / `mic`, the same files SPLIT writes). The engine, WAV writer and Library already handle them.
- `RecorderSettings.toCaptureConfig()`: INST/MIC override the stored file layout; BOTH uses it.
- Record tab: the mono check after a take only runs on stereo-only takes, so INST/MIC takes are never scanned.
- Video: the take's input channel is kept at start and passed to `TakeFinisher.finish(channel)`; a fixed channel replaces the empty-channel scan (AAC and WAV both mono).
- `SettingsScreen` (new file): Input, Files (only with Both), New file every. Opened from a gear icon; back arrow and system back close it.

## Files
- Modify: `audio/CaptureConfig.kt`, `ui/RecorderSettings.kt`, `ui/RecorderScreen.kt`, `ui/RecorderViewModel.kt`, `ui/VideoViewModel.kt`, `video/TakeFinisher.kt`, `ui/AppIcons.kt`, `MainActivity.kt`.
- Create: `ui/SettingsScreen.kt`, `ui/GainHaloMeter.kt`. Tests added to `test/.../ui/RecorderUiStateTest.kt`.

## Todo
- [x] InputChoice and OutputMode INST/MIC
- [x] Settings persisted and mapped to the capture config
- [x] Settings screen and gear icon
- [x] Video takes follow the input choice
- [x] Unit tests

## Success
Build, unit tests and lint pass. On the device: Mic gives one `<take>-mic.wav` mono; a video with Mic gives an AAC mono MP4 and a mono WAV.

## Risks
- A stale stored output of INST/MIC (from the debug autostart) is ignored: decode only accepts the three layouts.
