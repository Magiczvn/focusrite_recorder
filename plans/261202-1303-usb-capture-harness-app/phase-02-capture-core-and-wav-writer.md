# Phase 02: Capture core and WAV writer

## Context Links
- [plan.md](plan.md), `docs/system-architecture.md`, `docs/code-standards.md` (Audio code rules)

## Overview
- Priority: P0
- Status: Complete (2026-12-02). Independently reviewed; 10 of 11 findings fixed (report in `plans/reports/`). Verified on the JVM only: 20 unit tests, lint with 0 errors, writer output cross-checked with `scripts/analyze-wav.py` and ffmpeg. `UsbCaptureEngine`, `UsbInputDevices` and `RecordingStore` compile but have not run on a device.
- The `audio/` and `storage/` packages: device discovery, capture engine, WAV writer, level meter, events.

## Key Insights
- `ENCODING_PCM_FLOAT` only guarantees the app-side format. The HAL may still capture 16-bit; this phase must expose requested and reported values separately so Phase 05 can tell.
- `UNPROCESSED` is optional on devices; check `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` and report the source actually used.
- The writer must use positional writes for the header so the data position is never disturbed.

## Requirements
- Functional: enumerate USB inputs with their advertised rates/channels/encodings; capture stereo float at a requested rate from a chosen device; write float32 WAV; report peaks, dropped blocks and routing.
- Non-functional: no I/O or allocation churn on the capture thread; a killed process leaves a readable file; files under 200 lines.

## Architecture
`UsbCaptureEngine` (read loop) -> `WavFloatWriter` (bounded `ArrayBlockingQueue`, writer thread, `FileChannel`) and `LevelMeter`. Events through a `CaptureEvent` sealed type passed to a callback. `RecordingStore` supplies the `FileChannel` from MediaStore (`Recordings/UsbCapture`, no `IS_PENDING`).

## Related Code Files
- Create: `audio/UsbInputDevices.kt`, `audio/UsbCaptureEngine.kt`, `audio/WavFloatWriter.kt`, `audio/LevelMeter.kt`, `audio/CaptureEvent.kt`, `audio/CaptureConfig.kt`, `storage/RecordingStore.kt`
- Create tests: `WavFloatWriterTest.kt`, `LevelMeterTest.kt`

## Implementation Steps
1. `CaptureConfig` (device id, sample rate, channel count, source override) and `CaptureEvent`.
2. `UsbInputDevices`: filter `GET_DEVICES_INPUTS` by USB types; expose `sampleRates`, `channelCounts`, `encodings`.
3. `WavFloatWriter`: 44-byte header (format tag 3, 32-bit), bounded queue, `droppedBlocks`, header rewrite every 2 s and on close, refuse to pass the 4 GB limit, `force(true)` on close. Take a `FileChannel` so it is testable on the JVM with a temp file.
4. `LevelMeter`: per-channel peak and clip count per block, published through atomics.
5. `UsbCaptureEngine`: build `AudioRecord`, source selection, `setPreferredDevice`, routing check plus `OnRoutingChangedListener`, read loop with explicit handling of every negative return, release in `finally`.
6. `RecordingStore`: insert the MediaStore row, open read-write, return the channel and display path.
7. Unit tests: header bytes for known sizes, header correct after N blocks without close (simulated kill), overflow counted when the writer is stalled, peak maths.
8. `assembleDebug`, `testDebugUnitTest`, `lintDebug`.

## Todo List
- [x] Config and event types
- [x] Device discovery
- [x] WAV writer with periodic header rewrite
- [x] Level meter
- [x] Capture engine with routing verification
- [x] MediaStore store
- [x] Unit tests green
- [x] Output of a JVM-written WAV passes `scripts/analyze-wav.py` (`header_ok=yes`)

## Success Criteria
Unit tests pass; a WAV produced by the writer in a test is parsed correctly by `scripts/analyze-wav.py` and by `ffmpeg -i`.

## Risk Assessment
- Positional header write racing the data write: both happen on the writer thread only.
- Queue sized too small for slow storage: make capacity a constructor parameter and surface `droppedBlocks`.
- MediaStore read-write fd behaviour differing on One UI: verified on the device in Phase 03, not assumed here.

## Security Considerations
Files only under the app's own MediaStore entries; no broad storage permission.

## Next Steps
Phase 03 wires the engine into a foreground service.
