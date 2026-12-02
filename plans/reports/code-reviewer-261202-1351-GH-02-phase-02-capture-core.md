# Code review: Phase 02 capture core

Date: 2026-12-02 | Scope: `audio/`, `storage/`, unit tests | Method: independent read-only review, no device, no Gradle run by the reviewer.

Tags: [code] follows from source; [API] relies on framework behaviour as documented; [device] needs the S22 Ultra to confirm.

## Findings and disposition

| # | Sev | Tag | Finding | Disposition |
|---|---|---|---|---|
| 1 | High | code | One shared `running` flag: stop-then-start could leave the old loop alive, or let the old loop's cleanup stop the new session | Fixed. Per-session stop token; `start` refuses while the previous thread is alive; `isRunning` stays true until the thread exits |
| 2 | High | API | `reportedRate`/`reportedChannels` came from `AudioRecord.getSampleRate()`, which returns the requested client value | Fixed. Fields removed from `Started`; new `DeviceFormat` event from `AudioRecord.activeRecordingConfiguration` (device-side rate, channels, encoding, effects, silenced). `requestedSource` added |
| 3 | Med | device | Routing mismatch reported once, never cleared, no position | Fixed. `RoutingChanged` on every change with `matchesRequested` and `framesWritten`. Stopping on device removal is left to the Phase 03 service |
| 4 | Med | code | Stop could not be confirmed | Fixed in part. `join` returns Boolean. `stop()` still does not interrupt a blocked read (see open items) |
| 5 | Med | API | Clip threshold 1.0 misses the positive rail of integer PCM (max 32767/32768) | Fixed. Threshold is 32767/32768; test added |
| 6 | Low-Med | code | Cleanup in the read loop and in `start` not exception-safe | Fixed. Each cleanup step isolated; `Started` emitted after the thread exists; `start` releases on any `Throwable` |
| 7 | Low | code | `offer`/`close` check-then-act race | Mitigated. Final non-blocking drain after close; single-producer contract documented |
| 8 | Low | code | Constructor failure leaked the channel; non-IO exceptions in the writer thread left `failure` unset | Fixed. Channel closed on constructor failure; any `Exception` becomes `failure`; tests added |
| 9 | Low | device | Returned path assumed, MediaStore may rename duplicates | Fixed. Path read back from MediaStore, falls back to the requested name |
| 10 | Low | device | Mono request on a 2-input device is a framework downmix | Fixed by removal. Harness always captures stereo |
| 11 | Low | code | Float WAV without `fact` chunk / extended `fmt` is non-canonical | Not changed. ffmpeg and the analyzer accept it; revisit only if a tool rejects it |

## Tests added after review

Header size fields above 2 GB and at the maximum, frame-aligned limit, offers rejected after the limit on a running writer, I/O failure under a running writer with double close, channel closed on invalid arguments, positive full-scale clip from integer PCM. Total: 20 JVM tests, all passing.

## Not covered by tests

- Concurrent producer offering during `close()` (contract is single-producer, not enforced).
- The periodic header interval itself (the kill test uses interval 0).
- Everything touching `AudioRecord`, `AudioManager` and MediaStore: compiled only.

## Open items for Phase 03

- `stop()` does not unblock a `READ_BLOCKING` read. If the HAL stalls, `join(timeout)` returns false and the service must not start another capture or treat the file as final.
- `writer.close()` joins the writer thread without a bound; a stalled disk write delays `Stopped`.
- Whether `activeRecordingConfiguration.format` reflects the HAL stream format on One UI is unverified; compare with `dumpsys` in Phase 05.
- Decide whether losing the requested route mid-capture stops the capture or only marks it.
