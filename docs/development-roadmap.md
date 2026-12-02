# Development Roadmap

Last updated: 2026-12-02

## Milestone 1: Path A measurement harness

Plan: `plans/261202-1303-usb-capture-harness-app/plan.md`

| Phase | Status | Notes |
|---|---|---|
| 00 Agent harness (CLAUDE.md, docs, plan, analyzer script) | Complete | 2026-12-02 |
| 01 Toolchain and project scaffold | Complete | 2026-12-02; builds and lints, not yet installed on a device |
| 02 Capture core and WAV writer | Complete | 2026-12-02; writer and meter unit-tested, engine/device/MediaStore code compiled only |
| 03 Foreground service and device lifecycle | Code complete | 2026-12-02; builds, 36 JVM tests pass, reviewed. Never run on a phone: device check pending |
| 04 Diagnostics UI and debug automation | Code complete | 2026-12-02; builds, 62 JVM tests pass, reviewed. Never run on a phone: device check pending |
| 05 On-device measurement and Path A/B gate | Not started | Needs the S22 Ultra and Scarlett attached |

## Milestone 2 (depends on the Phase 05 gate)

- If Path A is viable: full recorder (recordings list, playback, mono split, file rotation before 4 GB, FLAC export, level meters).
- If not: Path B, a userspace UAC2 driver over libusb. Move the project to a path without spaces first.

## Open questions

See "Unverified assumptions" in `CLAUDE.md`. All are answered by Phase 05.
