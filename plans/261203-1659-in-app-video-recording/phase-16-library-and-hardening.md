# Phase 16: Library Video section, failure handling, device tests

## Context links
- [plan.md](plan.md), `ui/RecordingsScreen.kt`, `ui/RecordingCard.kt`, `storage/RecordingSessions.kt`

## Overview
Priority: medium | Status: In progress (Video section: watch and listen done 2026-12-04, device check pending)
Show video takes in the Library with their WAV, and harden the long-take cases.

## Key insights
- Video is kept apart from audio recording (user decision 2026-12-03): the Library gets an Audio | Video switch; the Audio section stays exactly as today.
- A video take = final MP4 in `Movies/UsbCapture` + its WAV(s) in `Recordings/UsbCapture/Video/`, sharing a title. The Video section lists takes from those two folders only; `RecordingSessions` grouping is reused per section, not merged.
- Playback of video in the app is out of scope: "Open" hands the MP4 to the system player; share sends the MP4 (and optionally the WAV).

## Requirements
- Functional: Audio | Video switch (remembered); in Video: thumbnail and thumbnail on the card; open, share, rename (both files, all-or-nothing as today), trash (both files); retry mux for a take whose mux failed.
- Non-functional: thermal warning from `PowerManager.getCurrentThermalStatus()` >= SEVERE; low-space stop before the disk fills.

## Related code files
- Modify: `storage/RecordingSessions.kt`, `ui/RecordingsScreen.kt`, `ui/RecordingCard.kt`, `ui/RecordingsViewModel.kt`, `ui/VideoScreen.kt`
- Create: `storage/VideoRepository.kt`, `ui/VideoTakeCard.kt`, `video/ThermalWatch.kt`

## Implementation steps
1. `VideoRepository` querying `Movies/UsbCapture` + `Recordings/UsbCapture/Video/`; tests for grouping and rename/trash of MP4 + WAV takes; a test that the Audio list never shows Video WAVs.
2. Card UI for video takes, open/share intents.
3. Mux retry for takes with a silent MP4 and no final MP4.
4. Thermal and free-space watches as stop causes.
5. Device tests: 30-min 1080p30 take (temperature, dropped blocks, file sizes), unplug mid-take, leave app mid-take, low-space simulation.

## Todo list
- [x] Grouping and repository changes + tests: `VideoLibrary` lists MP4s in `Movies/UsbCapture` (pending ones excluded) and joins them by title with WAV takes from `Recordings/UsbCapture/Video` (`RecordingRepository.load(folder)`); `VideoTakeItem.join` + 3 tests. Named `VideoLibrary`, not `VideoRepository`
- [x] Library "Audio | Video" switch beside the title; switching stops playback in both sections
- [x] Video card: thumbnail (`ContentResolver.loadThumbnail`) that opens the MP4 in the phone's player (`ACTION_VIEW`, read grant on that file only); the WAV with play/pause and seek (`PlaybackRow`, extracted from the Audio card and shared); takes missing their MP4 or WAV are still listed with a note
- [x] Device check of the Video section (2026-12-04, S22): 10 takes listed with thumbnails; WAV play, seek and replay from the end; switching to Audio stops it; the thumbnail opens the MP4 in the phone's player (VLC) and stops the WAV
- [ ] Delete for video takes (MP4 + WAV parts in one trash request; off while recording or adding sound). Share dropped by the user 2026-12-04. Device: the dialog lists the take's files and Deny deletes nothing; a confirmed MP4 + WAV delete not tested (user skipped)
- [ ] Name dialog after a video take (moved from phase 13) and rename of MP4 + WAV together
- [ ] Mux retry
- [ ] Thermal and space watches
- [ ] Long-take device report in `plans/reports/`
- [ ] Docs: roadmap, changelog, system-architecture

## Success criteria
30-minute take completes with 0 dropped blocks, a playable MP4 with sound and the WAV passing analyze-wav; all stop causes leave readable files.

## Risk assessment
Long 4K takes may hit thermal throttling; keep 4K off by default.

## Security considerations
Share uses MediaStore content URIs with read grants only.

## Next steps
Milestone 3 complete; FLAC export (phase 11) stays optional.
