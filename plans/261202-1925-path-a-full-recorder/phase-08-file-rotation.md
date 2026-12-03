# Phase 08: File rotation before the WAV limit

## Context Links
- [plan.md](plan.md), [phase-07](phase-07-mono-split.md), `WavWriter` size limit (`MAX_WAV_DATA_BYTES`)

## Overview
- Priority: P2. Status: Complete (2026-12-03). 87 JVM tests, lint clean, device check passed.
- Instead of stopping at the 4 GB WAV limit, continue the capture in a new numbered file with no gap.

## Key Insights
- At 16-bit stereo 48 kHz, 4 GB is about 6.2 hours, so rotation is rarely hit. A configurable part length (for example 60 minutes) is the more useful feature, and it also makes the files easier to handle.
- The swap happens on the writer thread between two blocks, so no samples are lost or duplicated.

## Requirements
- Part length: off (rotate only at the limit), 30, 60 or 120 minutes.
- Parts are named `<session>-part01.wav`, `-part02.wav` and so on, rotate together in split mode, and are contiguous: the sum of frames equals the frames captured.
- A rotation failure (for example MediaStore refusing a new file) stops the capture with a clear reason; the previous part stays final.

## Architecture
- **As built:** no `RotatingSink`. `WavWriter` takes a `Rotation(partFrames, openPart)` and delegates its files to `WavParts`, which switches parts between two blocks on the writer thread. The next part is opened before the current one is finalised, so a failed open stops the capture and leaves the previous part final. `CaptureSessionFiles.openSession` creates part 1 and the rotation; new parts are appended to `CaptureStatus.filePaths`. Naming: with `partMinutes`, `-part01` onwards; without, the first file keeps the plain name and later parts start at `-part02`. Part length is rounded up to the block boundary (40 ms at most).
- Original idea: a `RotatingSink` wraps the sinks from phase 07 and opens the next targets through a factory callback that runs on the writer thread (the I/O stays off the capture thread).
- The status carries the list of parts; `fileIsFinal` applies to all of them.

## Related Code Files
- Create: `audio/RotatingSink.kt`
- Modify: `CaptureService.kt`, `RecordingStore.kt`, `CaptureStatus.kt`, UI status panel
- Tests: `RotatingSinkTest` (frame continuity across parts, limit-triggered rotation with a tiny limit, failure on open)

## Implementation Steps
1. `RotatingSink` with a JVM test using a small `maxDataBytes` and a part length counted in frames.
2. Wire it into the service and the status.
3. Config option and an autostart extra (`--ei partMinutes`).
4. Device check: a 3-minute capture with 1-minute parts.

## Todo List
- [x] WavParts and Rotation (`WavWriterRotationTest`: contiguity, split together, limit rotation, failed open, oversized block)
- [x] Service and status wiring (`CaptureSessionFiles`)
- [x] Config and autostart extra (`partMinutes`, 1..1440)
- [x] Device: 1-minute parts, concatenation check (2026-12-03: 3 parts x 3 files, analyzer passes all, frame sum equals captured frames, mono files byte-identical to stereo channels per part, no step at the boundaries on ch2)
- [x] Docs updated

## Success Criteria
- 3 parts on the device; the analyzer passes each; concatenating the parts gives the full frame count with no discontinuity at the boundaries (checked on the ch1 noise floor and with a sine test signal if available).

## Risk Assessment
- MediaStore insert latency at rotation: the queue absorbs it (256 blocks is about 10 s at 48 kHz); drops are counted if not.

## Security Considerations
None new.

## Next Steps
Phases 09 and 10 present sessions with several files.
