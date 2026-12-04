# Development Roadmap

Last updated: 2026-12-04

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

## Milestone 3: In-app video with Scarlett audio

Approved 2026-12-03. CameraX films video only; the existing USB capture records the sound; after stop the WAV is encoded to AAC and muxed into the MP4, and the WAV is kept.

Plan: `plans/261203-1659-in-app-video-recording/plan.md`

| Phase | Status | Notes |
|---|---|---|
| 12 CameraX setup, permission, Video tab with preview | Complete | 2026-12-03; 138 JVM tests. CameraX 1.3.4 builds on SDK 34. Device: both lenses, preview + video streams 1920x1080 together, camera closes off-tab and on Home, permanent denial opens settings, Record-tab take unaffected |
| 13 Video-only recording started with the audio capture | Complete | 148 JVM tests. Device: 1 min take gives a portrait H.264 1080p MP4 (video only) and a clean 16-bit WAV; tab close, Home, notification Stop and USB unplug end both. Audio refused or rerouted means no video; timestamps moved to 15, video take naming to 16 |
| 14 WAV to AAC and remux into the final MP4 | Complete | 2026-12-03; 159 JVM tests. Device: 32 s take muxed in 3.7 s into H.264 1080p + AAC-LC 48 kHz stereo 256 kb/s, AAC levels match the WAV per channel; WAV kept; offset 0 until phase 15 |
| 15 A/V sync | Code complete, device-checked | 2026-12-04; 170 JVM tests. 3-2-1 countdown, own H.264 encoder behind CameraX, sound placed by the two BOOTTIME clocks, WAV cut to start with the MP4. Device: countdown on and off, cancel during countdown. Still open: clap measurement of the remaining offset (target ±20 ms, no drift over 10 min) |
| 16 Library Video section, failure handling, device tests | In progress | 2026-12-04; 162 JVM tests. Library Audio / Video switch; video takes with thumbnail (opens in the phone's player) and WAV playback, checked on the S22. Video take delete verified on the S22. Still open: rename, mux retry, thermal/space, long-take report |

## Recorder refinements (branch `feat/ui-redesign`, outside the milestone plans)

Requested by the user on 2026-12-04 after daily use; each item is in `docs/project-changelog.md`.

| Item | Status | Notes |
|---|---|---|
| Keep screen on, Bluetooth playback | Complete | Device-checked |
| Settings screen: record from Inst / Mic / Both (audio and video), files, part length | Complete | Device-checked; Mic-only takes are one mono WAV |
| Mono when one input stays silent | Code complete | User to test |
| Normalize after Stop (peak to -1 dBFS, max +30 dB) | Complete | Device-checked on audio and video takes; existing library WAVs normalized once from the PC |
| Meters before recording (`InputMonitor`, `LiveMeter`) | Complete | Plan `plans/261204-1841-idle-input-metering/plan.md`; device-checked |
| Gain-halo rings around the record button, molten palette, timer reset | Complete | Sizes set by the user on the S22 |
| UI/UX review fixes (P1, P2) | Complete | `plans/reports/ui-ux-review-261204-1951-app-ui-ux-review.md`. Not yet seen on the device: Quiet hint, "Stopping…" text, TalkBack reset-clip action. P3 (localisation, unlit contrast) left by the user |

## Open questions

Phase 05 answered the assumptions in `CLAUDE.md`. Still open: why USB string descriptors were null on the first attach, and whether any client can reach `hifi_input`.
