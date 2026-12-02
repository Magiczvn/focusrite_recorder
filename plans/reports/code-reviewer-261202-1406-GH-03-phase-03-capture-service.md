# Code review: Phase 03 foreground service

Date: 2026-12-02 | Scope: `service/`, `audio/CaptureLog.kt`, manifest, unit tests | Method: independent read-only review. No device, nothing in the service has executed.

Tags: [code] follows from source; [API] documented framework behaviour; [device] needs the S22 Ultra.

Overall: no critical or high defect. Foreground start and the one-capture-at-a-time guard were found sound. The defects were in what the harness reports.

## Findings and disposition

| # | Sev | Tag | Finding | Disposition |
|---|---|---|---|---|
| 1 | Med | code/device | Detach or route-mismatch stop logged as `reason=REQUESTED`; cause never in logcat | Fixed. `stop_requested cause=USER/DEVICE_DETACHED/ROUTE_MISMATCH` line; `stopCause` in status |
| 2 | Med | code | One `message` field overwritten by watchdog, route warning and late events | Fixed. Separate `stopCause`, `error`, `warning`, `stopTimedOut`; `Stopped` clears the timeout; events after the capture ended are ignored |
| 3 | Med | code/API | Result lost when the capture ends with nothing bound | Fixed. State moved to process-scoped `CaptureState` |
| 4 | Low-Med | code | `catch` in `startCapture` covered statements after the engine owned the writer | Fixed. `try` ends at `engine.start`; later failures are logged and never close the writer |
| 5 | Low-Med | API | Notification tap stacked a second `MainActivity` | Fixed. `launchMode="singleTop"` |
| 6 | Low | code | `onDestroy` left no terminal status; dropped or late `Stopped` | Fixed. `Stopped` still updates `CaptureState` after destroy; a join timeout sets `stopTimedOut` |
| 7 | Low | code | Closing a never-started writer drains inline on the main thread (about 100 ms) on a failed start | Accepted. No leak; only on the failure path |
| 8 | Low | device | A single transient wrong-route report ends the capture | Not changed. Check on the phone first; add debounce only if it happens |
| 9 | Low | API | Stop action unreachable without `POST_NOTIFICATIONS` or after the notification is swiped | Deferred to Phase 04: request the permission before the first start |
| 10 | Low | code | Refused start was silent | Fixed in part. `start_refused` line added. A failed pre-check still replaces the previous result |

## Tests added after review

Stop cause for a known wrong route (from `Started` and `RoutingChanged`), unknown route warns and clears, routing events ignored after a stop request and after the capture ended, `Stopped` from the error path, `Stopped` clears the stop timeout, format flag cleared when the format arrives late, ad hoc log lines with nulls and mixed lists. Total: 36 JVM tests, all passing.

## Not verified

- Every path through `CaptureService` (foreground start, notification, device callbacks, destroy): compiled only.
- `CaptureService.kt` is 218 lines, slightly over the 200-line guideline.

## Unresolved questions (Phase 05, on the phone)

- Does One UI reroute to the built-in mic on unplug, or return `ERROR_DEAD_OBJECT`? Decides whether `device_lost` or `stop_requested cause=...` appears.
- Does `AudioRecord.routedDevice` name the USB device immediately after `startRecording()`, or null / built-in mic transiently (finding 8)?
- Does One UI kill the process when the task is swiped from recents despite the foreground service?
