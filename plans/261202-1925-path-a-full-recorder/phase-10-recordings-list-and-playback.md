# Phase 10: Recordings list and playback

## Context Links
- [plan.md](plan.md), `storage/RecordingStore.kt`, phases 07-08 (sessions with several files)

## Overview
- Priority: P1. Status: Not started.
- List the app's recordings (MediaStore `Recordings/UsbCapture`), grouped by session, with duration, size and format. Play, rename, share and delete (trash).

## Key Insights
- No storage permission is needed for the app's own MediaStore items. Renaming or deleting items the app created works without user consent on API 30+; items from before a reinstall need `createWriteRequest` or `createTrashRequest` consent.
- `MediaPlayer` plays PCM WAV; no new dependency is needed.
- Use trash, not hard delete, so deletes can be undone (`MediaStore.createTrashRequest`, API 30+).

## Requirements
- List sorted by date, newest first, with sessions grouping split files and parts. Duration comes from the WAV header (frames and rate), not from a decoder.
- Playback of one file with play/pause, seek and position, stopped when recording starts.
- Rename (display name only), share through the system sheet (content URI with a read grant), and trash.
- A file whose header is not final is marked "incomplete" (for example after a killed process); it stays playable.

## Architecture
- `RecordingRepository` queries MediaStore and reads WAV headers on a background dispatcher. The header parser is pure, shares its format logic with the writer, and is tested.
- `RecordingsViewModel` plus `RecordingsScreen`, and a `PlaybackController` wrapping `MediaPlayer`, owned by the ViewModel and released in `onCleared`.

## Related Code Files
- Create: `storage/RecordingRepository.kt`, `audio/WavHeaderReader.kt`, `ui/RecordingsScreen.kt`, `ui/RecordingsViewModel.kt`, `ui/PlaybackController.kt`
- Modify: `AppNavigation.kt`, manifest (`<queries>` only if share needs it), strings
- Tests: `WavHeaderReaderTest` (valid, truncated, not-final header), session grouping

## Implementation Steps
1. `WavHeaderReader` with tests against files from `WavWriter`.
2. Repository query and session grouping.
3. List screen, then playback.
4. Rename, share and trash, with consent requests where needed.
5. Device check, including a file left by a killed process (`adb shell am kill` during a capture).

## Todo List
- [ ] WavHeaderReader (tests)
- [ ] Repository and grouping (tests)
- [ ] List and playback
- [ ] Rename, share, trash
- [ ] Device check including an incomplete file
- [ ] Docs updated

## Success Criteria
- Recordings from phases 06-08 are listed correctly; playback works; share opens the system sheet; trash removes an item and the system trash can restore it.

## Risk Assessment
- MediaStore differences on One UI (for example trash visibility): verify on the device.

## Security Considerations
- Share grants read access to one URI only (`FLAG_GRANT_READ_URI_PERMISSION`); no `INTERNET` permission.

## Next Steps
Phase 11 (optional) exports from this list.
