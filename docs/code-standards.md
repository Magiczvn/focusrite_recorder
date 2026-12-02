# Code Standards

## Language and layout

- Kotlin, Jetpack Compose, single `app` module, no DI framework. Constructor injection by hand.
- Kotlin files follow Kotlin convention: `PascalCase.kt`, one top-level class per file. Scripts and docs use kebab-case (`analyze-wav.py`, `device-test-protocol.md`).
- Code files stay under about 200 lines; split by responsibility, not by line count alone.
- Package root: `com.androidrecorder.capture` (placeholder, change before any release).
- `minSdk 31`, `targetSdk`/`compileSdk` as pinned in Phase 01.

## Audio code rules

- No allocation, logging, locks or I/O inside the read loop beyond the single buffer copy handed to the writer queue.
- Every negative return from `AudioRecord.read` is handled explicitly; none is ignored.
- `AudioRecord` is always released in a `finally` block.
- Shared state between the capture thread and UI goes through atomics or `StateFlow`, never unsynchronised fields.
- Requested values (sample rate, source, channels) and reported values are kept in separate fields and both shown. Never display a requested value as if it were measured.

## Errors

- Fail loudly at configuration time (`require`/`check` with a message naming the value). Report runtime failures as `CaptureEvent`s, not exceptions thrown across threads.
- No silent fallback that changes what is being recorded. Falling back from `UNPROCESSED` to `VOICE_RECOGNITION` is allowed and must be reported in `capture_started`.

## Tests

- JVM unit tests for everything that does not need a device: WAV header layout and sizes, header rewrite after partial writes, queue overflow counting, level meter maths.
- No mocked `AudioRecord` pretending to prove the capture path. Capture behaviour is verified on the device using `docs/device-test-protocol.md`.
- Never weaken or skip a failing test to get a green build.

## Commits

Conventional commits (`feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `chore:`), no AI references, no secrets, no `local.properties`.
