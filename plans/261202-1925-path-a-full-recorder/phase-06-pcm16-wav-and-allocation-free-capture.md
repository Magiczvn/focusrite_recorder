# Phase 06: 16-bit PCM WAV and allocation-free capture

## Context Links
- [plan.md](plan.md), `app/.../audio/WavFloatWriter.kt`, `PcmBlockReader.kt`, `UsbCaptureEngine.kt`, `scripts/analyze-wav.py`

## Overview
- Priority: P0. Status: Complete (2026-12-03). 74 JVM tests, lint clean; A1, P1 (2 min) and P2 pass on the S22 Ultra.
- Record `ENCODING_PCM_16BIT` and write 16-bit PCM WAV (format tag 1) by default. Float32 stays as a diagnostics choice.

## Key Insights
- The HAL is PCM_16 for every app request (Phase 05). Reading `short[]` gives the HAL samples bit-exact; float doubles the size and adds a conversion.
- `WavFloatWriter.offer` calls `copyOf` per block, which allocates on the capture thread and goes against the invariant. A fixed pool of preallocated blocks (free queue plus filled queue) removes that.

## Requirements
- Functional: the default capture is 16-bit stereo WAV at 48 kHz. Diagnostics can still choose float, PCM_32 or PCM_24_PACKED, written as float32 WAV.
- The meter works for both sample formats.
- The analyzer reads 16-bit PCM WAV and reports `grid=16-bit`.
- Non-functional: no per-block allocation on the capture thread. Drop accounting is unchanged: when the pool is empty, the block is dropped and counted.

## Architecture
- `WavWriter` (renamed from `WavFloatWriter`) takes a `SampleFormat` (PCM_16, FLOAT_32) that sets the format tag, bits per sample and frame size.
- Blocks are `ByteBuffer`s from a fixed pool. `offer` copies into a free buffer, `close` drains everything, and the header-rewrite logic is unchanged.
- `PcmBlockReader` gains a PCM_16 mode: `read(short[])` straight into a pooled buffer, with the meter fed from the shorts.
- `CaptureEncoding` gains `PCM_16`, which becomes the default. `encoding` decides the file format: PCM_16 writes 16-bit, everything else writes float32.

## Related Code Files
- Modify: `WavFloatWriter.kt` (rename to `WavWriter.kt`), `PcmBlockReader.kt`, `UsbCaptureEngine.kt`, `CaptureConfig.kt`, `LevelMeter.kt`, `CaptureService.kt` (writer construction), `scripts/analyze-wav.py`
- Tests: `WavFloatWriterTest` / `WavFloatWriterLimitsTest` (rename and parameterise by format), `LevelMeterTest`, `AutostartRequestTest`

## Implementation Steps
1. `SampleFormat` and header builder for format tag 1 and 3. Unit-test the bytes against a hand-built header.
2. Pooled block buffers in the writer; remove `copyOf`. Test that the pool runs dry and the drop count rises.
3. PCM_16 read path and meter input from shorts.
4. Default the encoding to PCM_16; the autostart `encoding` extra accepts `pcm_16`.
5. Analyzer: parse format tag 1 at 16 and 24 bits.
6. Docs: architecture, protocol, changelog.

## Todo List
- [x] SampleFormat and header (tests)
- [x] Pooled buffers, no per-block allocation (tests)
- [x] PCM_16 read path and meter
- [x] Default encoding PCM_16
- [x] Analyzer reads PCM WAV (already supported tag 1 at 16/24/32 bits; no change needed)
- [x] Device: A1, a 2 min P1, P2 (2026-12-03: 16-bit grid, header_ok, 0 drops, no gaps, 11.52 MB/min; P2 stops on ROUTE_MISMATCH with no frames written after the reroute)
- [x] Docs updated

## Success Criteria
- On the device: A1 writes a 16-bit WAV with `header_ok=yes` and `grid=16-bit`; dumpsys still shows PCM_16 48 kHz. P2 leaves a valid file with no built-in mic tail. Drops are 0.
- File size is about 11.5 MB per minute in stereo.

## Risk Assessment
- Renaming the writer touches the service and the tests: do it in one change and let the compiler find every call site.
- Pool sizing: keep the current queue capacity (256 blocks) so the drop behaviour stays the same.

## Security Considerations
No change: MediaStore only, no new permissions.

## Next Steps
Phase 07 reuses `WavWriter` for per-channel files.
