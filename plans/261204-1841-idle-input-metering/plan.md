# Idle input metering (meters before recording)

Status: done, device-checked (2026-12-04). Branch `feat/ui-redesign`.

Goal: the halo meters on the Record tab move before a take starts, so the gain can be set without making a throwaway take.

## Design
- `audio/InputMonitor`:
  - Opens the same `AudioRecord` a take would, through `CaptureRecordFactory` (48 kHz, PCM_16, source AUTO, preferred device = the USB input).
  - Reads on its own thread into a `LevelMeter`. It writes no file.
  - Blocks that arrive after the platform routes away from the USB device are not metered. This keeps the built-in mic off the meters.
  - Stops on a dead record.
- `ui/LiveMeter`:
  - Owns the monitor and a 100 ms ticker that hands peaks and clip counts to `MeterState.update`.
  - `watch(deviceId)` is idempotent. `watch(null)` stops it and releases the record.
- `RecorderViewModel`:
  - Monitors while the Record screen is visible, the app is started, `RECORD_AUDIO` is granted, a USB input is attached and no capture is active.
  - `record()` stops the monitor before `startCapture`, so only one record is open.
  - If the start fails, the next state change brings the monitor back.
- `RecorderScreen`: a lifecycle-aware effect reports visible (ON_START) and hidden (ON_STOP or leaving the tab).

## Trade-offs
- The microphone privacy indicator is on while the Record tab is open, and battery use is that of an open input stream. Both are accepted for gain setting. Leaving the tab or backgrounding the app stops it.
- Capture alone is safe on the Scarlett (start, stop, start works; CLAUDE.md). Playback is not involved.

## Todo
- [x] InputMonitor
- [x] LiveMeter and ViewModel wiring
- [x] Screen visibility effect
- [x] Build, tests, lint
- [x] Device check: meters move idle; Record still starts cleanly; leaving the tab releases the input
