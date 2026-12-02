# Plan: Path A USB capture measurement harness

Created: 2026-12-02 | Status: Phases 01-02 complete; Phases 03-04 code complete, device checks pending; Phase 05 needs the phone

## Goal

A minimal Android app that records from a USB audio interface through `AudioRecord` and reports what the device actually delivered, so the Path A vs Path B decision is made from measurements on the S22 Ultra with a Scarlett Solo 4th Gen.

## Out of scope until the Phase 05 gate

Recordings list, playback, mono split, file rotation, FLAC, monitoring, any NDK/libusb code.

## Phases

| # | Phase | Status | File |
|---|---|---|---|
| 01 | Toolchain and project scaffold | Complete | [phase-01](phase-01-toolchain-and-project-scaffold.md) |
| 02 | Capture core and WAV writer | Complete (JVM-verified; device code unrun) | [phase-02](phase-02-capture-core-and-wav-writer.md) |
| 03 | Foreground service and device lifecycle | Code complete; device check pending | [phase-03](phase-03-foreground-service-and-device-lifecycle.md) |
| 04 | Diagnostics UI and debug automation | Code complete; device check pending | [phase-04](phase-04-diagnostics-ui-and-debug-automation.md) |
| 05 | On-device measurement and Path A/B gate | Not started | [phase-05](phase-05-on-device-measurement-and-path-gate.md) |

Phases are sequential; each depends on the previous one.

## Key dependencies

- Toolchain at `D:/Tools/android-build` (JDK 17, SDK 34); see `CLAUDE.md`.
- S22 Ultra with USB debugging, Scarlett Solo 4th Gen, ideally wireless debugging so the USB-C port is free.
- `python` and `ffmpeg` on the dev machine (both present) for `scripts/analyze-wav.py` and spectrograms.

## References

- `CLAUDE.md` (invariants, unverified assumptions)
- `docs/system-architecture.md`, `docs/code-standards.md`, `docs/device-test-protocol.md`

## Verification per phase

01-04: `assembleDebug`, `testDebugUnitTest`, `lintDebug` all pass. 03-05 additionally need the device. A phase verified only by compilation must be reported as such.
