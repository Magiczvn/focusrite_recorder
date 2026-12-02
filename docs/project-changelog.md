# Project Changelog

## 2026-12-02

### Added
- Capture core (Phase 02): `UsbCaptureEngine`, `WavFloatWriter` (bounded queue, periodic header rewrite, 4 GB guard), `LevelMeter`, `UsbInputDevices`, `CaptureRecordFactory`, `RecordingStore`, with 20 JVM unit tests. Independently reviewed; fixes include per-session stop handling, a device-side format event, and a clip threshold that catches the positive rail. Test results and lint findings now print to the console.
- Gradle project scaffold (Phase 01): single `app` module, Kotlin 2.0.20, Compose, AGP 8.5.2 on Gradle 8.7, `compileSdk` 34, `minSdk` 31, manifest with microphone foreground-service permissions and no `INTERNET`, placeholder `MainActivity`.
- Agent harness: `CLAUDE.md`, `docs/` (architecture, code standards, device test protocol, roadmap), implementation plan for the Path A measurement harness.
- `scripts/analyze-wav.py`: offline WAV analyzer (effective bit-depth grid, per-channel peak/RMS/DC, clipping, digital silence, header consistency).

### Decisions
- 48V phantom power is off by default for all development and measurement; phantom-on is an optional case (P3).
- Path A (Android audio stack via `AudioRecord`) first; Path B (libusb UAC2 driver) deferred behind the Phase 05 measurement gate.
- First deliverable is a measurement harness, not a full recorder.
