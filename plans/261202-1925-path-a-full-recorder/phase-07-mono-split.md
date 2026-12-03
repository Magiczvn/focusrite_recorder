# Phase 07: Mono split (one file per input)

## Context Links
- [plan.md](plan.md), [phase-06](phase-06-pcm16-wav-and-allocation-free-capture.md), `storage/RecordingStore.kt`

## Overview
- Priority: P1. Status: Complete (2026-12-03). 81 JVM tests, lint clean, device check passed.
- An option to write the Scarlett inputs as separate mono files ("Mic" from ch1, "Inst" from ch2) instead of one stereo file.

## Key Insights
- Capture stays stereo; mono capture downmixes both inputs. The split happens after the read.
- De-interleaving is cheap, but it must not allocate on the capture thread. It runs on the writer thread, which receives the interleaved pooled block.

## Requirements
- Output modes: stereo (default), split (two mono files), or both.
- The split files share a session timestamp and are named `<session>-mic.wav` and `<session>-inst.wav`.
- Each file has its own header rewrite and finalisation. `fileIsFinal` covers every file in the session.
- One writer failure stops the session, and the reason names the file.

## Architecture
- **As built (simpler than planned):** no `CaptureSink`/`SplitSink`. `WavWriter` takes a list of `WavOutput`s and writes every block to each `WavTrack` (whole stream, or one channel de-interleaved to mono on the writer thread). The engine is unchanged, all files always hold the same frames, a size limit is checked on every file before any is written, and failures name the file. `RecordingStore.createSession` creates all files or none; `CaptureStatus.filePaths` lists them.
- Original idea: `CaptureSink` interface (`offer`, `close`, `failure`, `framesWritten`) with `StereoSink` (one `WavWriter`) and `SplitSink` (one writer thread that de-interleaves into two channels). The engine talks to `CaptureSink` only.
- `RecordingStore.create` returns a `RecordingSession` with one or more targets.
- `CaptureStatus.filePath` becomes a list of paths; the UI shows all of them.

## Related Code Files
- Modify: `UsbCaptureEngine.kt`, `CaptureService.kt`, `RecordingStore.kt`, `CaptureStatus.kt`, `CaptureStatusPanel.kt`, `CaptureConfig.kt`
- Create: `audio/CaptureSink.kt`, `audio/SplitSink.kt`
- Tests: `SplitSinkTest` (de-interleave correctness, both files finalised), `CaptureStatusTest` (multi-file final state)

## Implementation Steps
1. `CaptureSink` abstraction; wrap the existing writer as `StereoSink` with no behaviour change.
2. `SplitSink` with a JVM test that feeds a known interleaved ramp and checks both files.
3. Session model in `RecordingStore` and `CaptureStatus`.
4. Config option and an autostart extra (`--es output stereo|split|both`).
5. Device check, then docs.

## Todo List
- [x] Multi-output WavWriter and WavTrack (replaces CaptureSink/StereoSink; existing tests green)
- [x] De-interleave to mono (`WavWriterSplitTest`)
- [x] Session model and status (`createSession`, `filePaths`)
- [x] Config and autostart extra (`OutputMode`, `--es output`)
- [x] Device: split capture, analyzer on each file, P2 (2026-12-03: `both` 695,040 frames in all three files, mic/inst byte-identical to stereo ch1/ch2; split P2 stops on ROUTE_MISMATCH at 888,960 frames in both files)
- [x] Docs updated

## Success Criteria
- On the device, a split capture gives two valid mono WAVs of equal length. The ch1 file has the mic noise floor, and the ch2 file has the instrument signal.

## Risk Assessment
- Partial failure, where one file fails and the other is fine: the session is reported as not final and the failing file is named.

## Security Considerations
None new.

## Next Steps
Phase 08 rotates every file in a session together.
