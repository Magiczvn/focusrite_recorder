# Code review: storage, state, platform glue

Date 2026-12-03. Scope: `storage/`, `MainActivity.kt`, non-layout files in `ui/`. Read-only review of the working tree (uncommitted multi-select included). Nothing was run: no Gradle, no adb, no device. Paths below are relative to `app/src/main/java/com/androidrecorder/capture/`.

Counts: Critical 0, Important 3, Minor 5.

## Important

### I1. Renaming a take to a name already in use: wrong success message, take breaks apart, or two takes merge
Files: `storage/RecordingRepository.kt:54-65`, `ui/RecorderViewModel.kt:107-125` (`nameTake`), `ui/RecordingsViewModel.kt:122-136`, `storage/RecordingSessions.kt:60-63`.

No path checks whether the new title is already a take. `rename` only checks the row count:
```kotlin
val values = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, file.name.withSession(title)) }
if (resolver.update(uriOf(file), values, null, null) != 1) throw IOException("could not rename ${file.displayName}")
```
Normal use reaches it: the "Name this recording" dialog after every Stop, user types `guitar` for a second take.

a) Same shape (both stereo): MediaStore does not fail, it picks a free name. AOSP `MediaProvider.updateInternal` calls `ensureUniqueFileColumns` once a real move is confirmed, so the file becomes `guitar (1).wav` and `update` returns 1. App shows "Saved as guitar." / "Renamed 1 file."; Library shows `guitar (1)`. The app never reads the stored name back after a rename (`RecordingStore.storedPath` does this for create only).

b) Same shape, split or multi-part: files become `guitar-inst (1).wav`, `guitar-mic (1).wav`. `RecordingName.PATTERN` needs the suffix right before `.wav`, so each parses as its own session with `track = null`. One take becomes two Library rows, both looking like stereo takes. Renaming one of those rows later writes `<new>.wav`: the inst/mic (or part number) marker is gone from the file name for good.

c) Different shape (existing `guitar.wav` stereo, new split take named `guitar`): no file name collides, all updates succeed, and `group` (`files.groupBy { it.name.session }`) shows ONE take `guitar` with stereo + inst + mic. Delete on that row trashes both takes; rename renames both; duration is the max of the two. Same for single-file vs parts (`guitar.wav` + `guitar-part01.wav`...).

Severity Important (trash of a merged row removes a take the user did not mean; recoverable from system trash). Confidence: (c) high, pure app logic. (a)/(b) medium: read from AOSP MediaProvider source (main branch), not run on the S22 / One UI 8.

### I2. A user-chosen name ending in `-mic`, `-inst` or `-partNN` is re-read as a track or part suffix
Files: `storage/RecordingSessions.kt:24-30`, `storage/RecordingRepository.kt:93-94` (`sanitizeTitle` lets it through).
```kotlin
private val PATTERN = Regex("""^(.+?)(?:-part(\d{2,}))?(?:-(mic|inst))?\.wav$""", RegexOption.IGNORE_CASE)
```
Scenarios:
- Stereo take named `vocal-mic` -> file `vocal-mic.wav` -> parsed session `vocal`, track `mic`. Toast says "Saved as vocal-mic."; Library shows title `vocal` with a mic track. If a take `vocal` exists the two merge into one row (same consequences as I1c). Case-insensitive, so `Lead-MIC` too.
- Stereo take named `song-part02` -> session `song`, part 2. Merged with an existing `song`, and `durationMs` sums both files as parts of one track (`parts.sumOf`), so the row shows a wrong length.
- Next rename of such a row uses `withSession`, which keeps the bogus suffix: `vocal` -> `x` gives `x-mic.wav`.
Not covered by `RecordingSessionsTest` (it only parses names the store generates). Confidence high.

### I3. A multi-file rename that fails part way leaves the take split, with no rollback
File: `storage/RecordingRepository.kt:58-62` (loop quoted in I1; "stops at the first failure and reports it").
Scenario: split take in 2 parts (4 files). File 3 no longer matches (trashed in a file manager after the list loaded; the Library dialog renames the `RecordingSession` object captured when it opened, `ui/RecordingsScreen.kt:58,75`) -> `update` returns 0 -> `IOException`. Files 1-2 carry the new title, 3-4 the old one: two rows, each a partial take, and only "Rename failed: could not rename ..." as explanation. Recoverable by renaming the remaining row to the same title, which the user has no way to know. Confidence: logic high; trigger is rare.

## Minor

### M1. Dismissing the permission dialog is treated as "don't ask again"
File: `MainActivity.kt:53-54`.
```kotlin
recordAudioBlocked = !isGranted(Manifest.permission.RECORD_AUDIO) &&
    !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
```
First launch, user taps outside the dialog (Android 11+ does not count that as a denial, rationale stays false) -> `recordAudioBlocked = true` -> Grant button opens app settings instead of asking again. Also `recordAudioBlocked` is a plain field: after rotation it is false, so one tap on Grant does nothing visible when the permission really is blocked. Confidence medium (platform behaviour from memory, not run).

### M2. Name dialog can appear late and for a take that has changed
Files: `ui/RecorderViewModel.kt:134-143`, `ui/AppNavigation.kt:48-52` (only the current tab is composed).
Tap Stop, switch to Library before `Stopped` arrives: `naming` is set but the dialog lives in `RecorderScreen`. The user can rename or trash that take in the Library; back on Record the dialog shows the old name, and Save gives "Could not rename (the recording was not found). Saved as <old>." for a take that was renamed or trashed. Confidence high on the code path.

### M3. `nameOnFinish` stays set when Stop does nothing
File: `ui/RecorderViewModel.kt:101-104`.
```kotlin
fun stop() {
    nameOnFinish = true
    connection.service.value?.stopCapture(StopCause.USER)
}
```
`stopCapture` returns early unless the phase is STARTING/RECORDING, and the service can be null. A Stop tap that lands just after the take ended on its own (time limit, detach) leaves the flag true; the next take, stopped from the notification, then asks for a name although the comment says only takes stopped from this screen do. Confidence medium (needs a tap inside one recomposition).

### M4. A failed first listing leaves the Library loading forever
File: `ui/RecordingsViewModel.kt:60,103-105`. `loading = list == null`; on an exception from `repository.load()` only a toast is sent and `sessions` stays null. No retry until MediaStore changes or a capture ends. Confidence high on code, trigger rare.

### M5. Trash result after process death reports zero
File: `ui/RecordingsViewModel.kt:51,156`. `pendingTrash` lives only in the view model. Process killed while the system trash dialog is up, user confirms -> "Moved 0 recordings to the trash." Confidence medium.

## Checked and sound
- Autostart hook: `handleAutostart` returns on `!BuildConfig.DEBUG` before any extra is read (`MainActivity.kt:146`); `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` blocks Recents; recreation skipped via `savedInstanceState == null`; `onNewIntent` goes through the same gate; `parse` re-checks `isDebugBuild`. Policy expiry, drop-when-active and replace-pending are consistent.
- Coroutine cancellation: both view models rethrow `CancellationException`; `delay` in `reload` sits outside the try. Debounced reload vs explicit reload vs rename: last one wins, converges.
- Selection: pruned on every reload; recorded take cannot be picked, is excluded by `selectAll` and again in `trashSelectedRequest`; single trash is hidden in selection mode, so clearing the selection on confirm is right.
- Rename/trash/select/share of the take being recorded: blocked in the view model (`isBeingRecorded`, covers STOPPING and all parts) and in the UI.
- `nameTake`: reloads the session, so all parts and tracks are renamed; only offered when `fileIsFinal` and `isCleanFinish`; `Stopped` is emitted after `writer.close()`. Rotation keeps the pending name (view model); process death just keeps the timestamp name.
- `Notices`: one collector per instance, buffered channel, nothing duplicated.
- `PlaybackController`: player released on every path (catch, error listener, stop, `onCleared`); no call on a released player; `resolve` returning null for a missing device is handled by `setPreferredDevice(null)`; playback stopped on capture start and refused while active.
- Share: read grant only, `clipData` carries every URI, no exported provider. `combine` usage (5 flows) correct. `MeterState` clip counts reset through `idle()`. `RecorderSettings.decode` tolerates stale prefs. `CaptureConnection` bind/unbind balanced.
- Tests: `storage/` has only `RecordingSessionsTest`; no test covers `RecordingRepository.rename`, `sanitizeTitle`, user-chosen names, or any view model.

## Unresolved questions
- I1a/b: is the `name (1).wav` behaviour the same on One UI 8? Needs one rename onto an existing name on the phone, then `adb shell ls`.
- A title starting with `.` passes `sanitizeTitle` and gives a dot file. Whether MediaStore then drops it from the audio collection (take vanishes from the Library, file stays on disk) was not confirmed.
- Titles over about 240 UTF-8 bytes (100 chars is the cap, Vietnamese letters take 2-3 bytes): MediaStore may trim each file name differently because suffix lengths differ, which would split the take. Not confirmed.
- Case-only rename (`take` -> `Take`): AOSP logs "Identical paths ... not moving"; the app would still report success. Not confirmed.
- M1: dismissal behaviour should be confirmed on the phone.
