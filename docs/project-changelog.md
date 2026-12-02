# Project Changelog

## 2026-12-02

### Added
- Agent harness: `CLAUDE.md`, `docs/` (architecture, code standards, device test protocol, roadmap), implementation plan for the Path A measurement harness.
- `scripts/analyze-wav.py`: offline WAV analyzer (effective bit-depth grid, per-channel peak/RMS/DC, clipping, digital silence, header consistency).

### Decisions
- Path A (Android audio stack via `AudioRecord`) first; Path B (libusb UAC2 driver) deferred behind the Phase 05 measurement gate.
- First deliverable is a measurement harness, not a full recorder.
