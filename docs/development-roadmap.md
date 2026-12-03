# Development Roadmap

Last updated: 2026-12-03

## Milestone 1: Path A measurement harness

Plan: `plans/261202-1303-usb-capture-harness-app/plan.md`

| Phase | Status | Notes |
|---|---|---|
| 00 Agent harness (CLAUDE.md, docs, plan, analyzer script) | Complete | 2026-12-02 |
| 01 Toolchain and project scaffold | Complete | 2026-12-02; builds and lints, not yet installed on a device |
| 02 Capture core and WAV writer | Complete | 2026-12-02; writer and meter unit-tested, engine/device/MediaStore code compiled only |
| 03 Foreground service and device lifecycle | Code complete | 2026-12-02; builds, 36 JVM tests pass, reviewed. Never run on a phone: device check pending |
| 04 Diagnostics UI and debug automation | Code complete | 2026-12-02; builds, 62 JVM tests pass, reviewed. Never run on a phone: device check pending |
| 05 On-device measurement and Path A/B gate | Complete | 2026-12-02: Path A viable at 16-bit/48 kHz (HAL limit for apps); P1 and P2 pass after the reroute fix; the stock recorder is mono AAC. Phase 03-04 device checks covered by the matrix. Path B only if 24-bit is required. `plans/reports/measurement-261202-1830-GH-04-path-a-s22-ultra.md` |

## Milestone 2: Path A full recorder

Decision 2026-12-02: the user chose Path A (16-bit/48 kHz). Path B (24-bit through a userspace UAC2 driver) is deferred and may be revisited.

Plan: `plans/261202-1925-path-a-full-recorder/plan.md`

| Phase | Status | Notes |
|---|---|---|
| 06 16-bit PCM WAV and allocation-free capture | Complete | 2026-12-03; 74 JVM tests. Device: A1, 2 min P1 and P2 pass (16-bit grid, 0 drops, no gaps, 11.52 MB/min, no built-in mic tail on unplug). Default file format is 16-bit WAV, bit-exact to the HAL |
| 07 Mono split | Complete | 2026-12-03; 81 JVM tests. `--es output stereo|split|both`; device: `both` gives three valid 16-bit files of equal length, mono files byte-identical to the stereo channels; split P2 stops both files at the same frame with no built-in mic tail |
| 08 File rotation | Complete | 2026-12-03; 87 JVM tests. `--ei partMinutes`; parts switch between blocks on the writer thread, and also at the WAV size limit. Device: 170 s at 1-minute parts in `both` mode gives 3 parts x 3 files, all valid 16-bit, 2,880,000 + 2,880,000 + 2,376,960 frames = frames captured, 0 drops |
| 09 Recorder screen | Complete | 2026-12-03; 103 JVM tests. Recorder tab (one-tap record, elapsed time, Mic/Inst meters with peak hold, clip latch and gain hint, saved output/part settings) and Diagnostics tab. Source AUTO now tries UNPROCESSED first. Device: record from launch, meters follow the Inst signal, unplugging shows a plain message and leaves a final file |
| 10 Recordings list and playback | Complete | 2026-12-03; 114 JVM tests. Library tab (was Recordings): sessions grouping split files and parts, duration from the WAV header, incomplete flag, play/pause/seek, rename (whole session), share, trash via the system request. Device: list, playback, rename and trash (30-day MediaStore trash) verified |
| 11 FLAC export | Not started, optional | Spike first: MediaCodec output format |

## Open questions

Phase 05 answered the assumptions in `CLAUDE.md`. Still open: why USB string descriptors were null on the first attach, and whether any client can reach `hifi_input`.
