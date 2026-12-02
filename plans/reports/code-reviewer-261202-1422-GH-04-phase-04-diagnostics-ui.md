# Code review: Phase 04 diagnostics UI and debug autostart

Date: 2026-12-02 | Scope: `MainActivity`, `ui/`, service time limit | Method: independent read-only review. No device; nothing here has executed.

Tags: [code] follows from source; [API] documented framework behaviour; [device] needs the S22 Ultra.

## Findings and disposition

| # | Tag | Finding | Disposition |
|---|---|---|---|
| 1 | code | "File state: final" shown after a write or finalisation failure (`Stopped` did not carry the writer failure) | Fixed. `Stopped.writerFailure`; `CaptureStatus.fileIsFinal` (pure, tested) also excludes `WRITE_ERROR` and stop timeout; banner for the failure |
| 2 | code | Reopening from Recents replays the launch intent and starts a new capture | Fixed. Skips intents with `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` |
| 3 | device | Autostart while locked or screen off fails to enter the foreground | Fixed. Autostart waits for the activity to be started; reason shown on screen and in the protocol |
| 4 | code | Pending autostart never expired; a missing device consumed it | Fixed. `AutostartPolicy` (pure, tested): waits up to 10 s for every condition, including the device, then drops with the reason; note shown on screen |
| 5 | code | Dead permission buttons after "don't ask again" | Fixed. Detected in the launcher callback; button opens the app settings |
| 6 | code | Permission prompt re-launched on every recreation | Fixed. Prompt only when `savedInstanceState == null` |
| 7 | API | Notification state assumed enabled on API 31-32 and ignored a disabled app switch | Fixed. `NotificationManagerCompat.areNotificationsEnabled()` |
| 8 | API | Release builds unparcelled extras from any app (crash risk on API 31-32) | Fixed. `BuildConfig.DEBUG` checked before reading extras; reading wrapped in `runCatching` |
| 9 | code | Time limit counted from the request, including startup | Fixed. Limit posted on `Started` |

Also from the review, accepted as designed: in a debug build any app can start a capture of up to 600 s.

## Tests

62 JVM tests, all passing. Added after review: `AutostartPolicyTest` (7), `fileIsFinal`, device fallback, duration rounding at the tenths boundary.

## Not verified

- Activity, ViewModel, binding, permission dialogs and Compose layout: compiled only.
- `CaptureService.kt` is 214 lines after extracting `MetricsPublisher`; slightly over the 200-line guideline.

## Unresolved questions

- Android version on the S22 Ultra (finding 8 matters mostly on API 31-32).
- Does `am start` with the screen on but the keyguard dismissed by swipe count as foreground on One UI?
