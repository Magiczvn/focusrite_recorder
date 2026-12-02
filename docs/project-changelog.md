# Project Changelog

## 2026-12-02

### Added
- Diagnostics UI (Phase 04): one Compose screen with USB input, rate and source pickers, start/stop, requested vs device-side format, routing, levels, last-stop details and an explicit final/not-final file state. Debug-only adb autostart (`--ez autostart true --ei rate --es source --ei seconds`) with a 10 s wait for its conditions; the service enforces the time limit. Permission flow handles permanent denial. 62 JVM unit tests in total. Not yet run on a device.
- Capture service (Phase 03): `CaptureService` (microphone foreground service), process-scoped `CaptureState`, `CaptureStatus` reducer with separate stop cause, error, warning and stop-timeout, ongoing notification with Stop, structured logcat lines via `CaptureLog`. 36 JVM unit tests in total. Not yet run on a device.
- Capture core (Phase 02): `UsbCaptureEngine`, `WavFloatWriter` (bounded queue, periodic header rewrite, 4 GB guard), `LevelMeter`, `UsbInputDevices`, `CaptureRecordFactory`, `RecordingStore`, with 20 JVM unit tests. Independently reviewed; fixes include per-session stop handling, a device-side format event, and a clip threshold that catches the positive rail. Test results and lint findings now print to the console.
- Gradle project scaffold (Phase 01): single `app` module, Kotlin 2.0.20, Compose, AGP 8.5.2 on Gradle 8.7, `compileSdk` 34, `minSdk` 31, manifest with microphone foreground-service permissions and no `INTERNET`, placeholder `MainActivity`.
- Agent harness: `CLAUDE.md`, `docs/` (architecture, code standards, device test protocol, roadmap), implementation plan for the Path A measurement harness.
- `scripts/analyze-wav.py`: offline WAV analyzer (effective bit-depth grid, per-channel peak/RMS/DC, clipping, digital silence, header consistency).

### Decisions
- Autostart is debug-only and ignored on reopen from Recents; in a debug build any app can trigger a capture of up to 600 s.
- A capture stops when audio is routed to another known device or the requested USB input is detached; an unknown route only raises a warning.
- 48V phantom power is off by default for all development and measurement; phantom-on is an optional case (P3).
- Path A (Android audio stack via `AudioRecord`) first; Path B (libusb UAC2 driver) deferred behind the Phase 05 measurement gate.
- First deliverable is a measurement harness, not a full recorder.
