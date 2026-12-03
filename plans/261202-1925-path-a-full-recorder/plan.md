# Plan: Path A full recorder (Milestone 2)

Created: 2026-12-02 | Status: Phases 06-10 complete; Phase 11 (optional) next

## Goal

Turn the measurement harness into a recorder for daily use on the S22 Ultra with the Scarlett Solo 4th Gen. Capture stays on Path A, which delivers 16-bit/48 kHz, two channels, UNPROCESSED (see `plans/reports/measurement-261202-1830-GH-04-path-a-s22-ultra.md`).

## Decisions carried in

- The HAL gives apps PCM_16 at no more than 48 kHz, so the file format is 16-bit PCM WAV: bit-exact to the HAL and half the size of float32. Float stays available as a diagnostics option.
- Path B (24-bit) is deferred. Nothing in this plan may block reopening it: the storage, UI and list layers must not assume 16-bit.
- The invariants in `CLAUDE.md` still hold, in particular: no file I/O, allocation or logging on the capture thread; never record from the built-in mic; a file is final only when `fileIsFinal` says so.

## Phases

| # | Phase | Status | File |
|---|---|---|---|
| 06 | 16-bit PCM WAV and allocation-free capture | Complete (2026-12-03) | [phase-06](phase-06-pcm16-wav-and-allocation-free-capture.md) |
| 07 | Mono split (one file per input) | Complete (2026-12-03) | [phase-07](phase-07-mono-split.md) |
| 08 | File rotation before the WAV limit | Complete (2026-12-03) | [phase-08](phase-08-file-rotation.md) |
| 09 | Recorder screen | Complete (2026-12-03) | [phase-09](phase-09-recorder-screen.md) |
| 10 | Recordings list and playback | Complete (2026-12-03) | [phase-10](phase-10-recordings-list-and-playback.md) |
| 11 | FLAC export (optional) | Not started | [phase-11](phase-11-flac-export.md) |

Phases are sequential: 07 and 08 build on the writer from 06, and 09 and 10 build on the storage model from 06 to 08. Phase 11 is optional and can be dropped.

## Key dependencies

- The toolchain and device setup from `CLAUDE.md` (JDK 17, SDK 34, adb over Wi-Fi; the Scarlett uses the USB-C port).
- `scripts/analyze-wav.py` must learn 16-bit PCM WAV (phase 06).
- The device test protocol is reused: every phase that touches capture repeats A1, P1 (shortened) and P2 on the device.

## Verification per phase

`assembleDebug`, `testDebugUnitTest` and `lintDebug` pass. Then a device check on the S22 as listed in each phase. A phase verified only by compilation is reported as such.

## References

- `CLAUDE.md`, `docs/system-architecture.md`, `docs/code-standards.md`, `docs/device-test-protocol.md`
- Milestone 1: `plans/261202-1303-usb-capture-harness-app/plan.md`
