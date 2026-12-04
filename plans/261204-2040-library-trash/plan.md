# Library trash: list, restore, delete for good

Status: done, device-checked except a confirmed delete for good (2026-12-04). Requested by the user after deleted takes did not show in Samsung's Gallery or My Files recycle bins.

## Why
- Library deletes go through `MediaStore.createTrashRequest`: Android renames each file to `.trashed-<expiry>-<name>` in the same folder and deletes it 30 days later.
- Samsung's Gallery and My Files recycle bins only list what those apps deleted, so the user sees no trace. On the S22: 110 trashed files, 826 MB.

## Design
- `storage/TrashBin`:
  - Queries the app's trashed items with `QUERY_ARG_MATCH_TRASHED = MATCH_ONLY`:
    - the audio collection under `Recordings/UsbCapture/` (Audio and Video WAVs),
    - the video collection under `Movies/UsbCapture/`.
  - Reads `DATE_EXPIRES` for each item.
  - Groups files by take title, after stripping the `.trashed-<n>-` prefix and the part and track suffixes. This matches how the Library deletes: one take at a time.
  - `restoreRequest(takes)` uses `createTrashRequest(..., false)`; `deleteRequest(takes)` uses `createDeleteRequest`. The system dialog is the user's confirmation for each.
- `ui/TrashViewModel`:
  - Loads off the main thread and reloads when MediaStore changes.
  - Shows a toast after each system dialog.
- `ui/TrashList`: a third Library section, "Trash".
  - Header with the count, total size, and when Android deletes items.
  - "Empty trash" button.
  - One card per take: kind (Audio or Video), file count, size, days left, and Restore / Delete buttons.
- `MainActivity`: one launcher for both requests. The view model remembers which request it sent.

## Todo
- [x] TrashBin and the name/grouping logic, with unit tests for the pure part
- [x] TrashViewModel, TrashList, Library section, MainActivity wiring
- [x] Build, tests, lint
- [x] Device check: list matches `.trashed-*` files; restore one take shows it in Library again (delete for good: dialog and decline checked, confirm left to the user)
- [x] Docs: changelog, architecture

## Risks
- Items whose owner is not this app (pushed by adb, or created by an older install) are not returned without storage permission. This is accepted.
- A take restored into a name that is now in use: MediaStore renames it (`name (1).wav`). The Library then shows it as a separate take. This is rare and accepted.
