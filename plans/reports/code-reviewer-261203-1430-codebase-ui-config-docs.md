# Code review: UI, config, analysis script, tests, docs

Date 2026-12-03. Branch `feat/ui-redesign`, working tree as on disk (uncommitted Library multi-select included).
Scope: A Compose UI, B build/platform config, C `scripts/analyze-wav.py`, D test gaps, E docs vs code.
Not run: Gradle, adb, device. Script findings were reproduced with generated WAVs (see "What was run").

Counts: Critical 0, Important 4, Minor 9.

## Important

### I1 (C) Clipping at positive full scale is not counted for integer PCM
`scripts/analyze-wav.py:72-73` scales by `1 << (bits-1)`, so +32767 becomes 0.99997; `:104` counts only
`v >= 1.0 or v <= -1.0`. For PCM16/24/32 the positive rail can never match.
```python
scale = float(1 << (bits - 1))            # 73: return [v / scale for v in ints], ints
clipped = sum(1 for v in samples if v >= 1.0 or v <= -1.0)
```
Scenario: a take clipped on positive peaks only (asymmetric source) prints `clipped=0`; a symmetric clip is
under-counted by about half. Reproduced: sine pinned at +32767 for ~1500 samples, floor at -20000 ->
`peak_dbfs=-0.00 ... clipped=0`. The app disagrees with its own evidence tool: `audio/LevelMeter.kt:57`
uses `CLIP_LEVEL = 32767f / 32768f` on the magnitude. Fix: for integer data compare ints against
`max_int` / `min_int` (or use the same threshold as `LevelMeter`). Confidence: high.

### I2 (C) Digital silence is reported as `grid=16-bit` on 24-bit and float files
`scripts/analyze-wav.py:83` and `:88`: `all(...)` over all-zero samples is true at the first depth tried.
```python
if all((v & mask) == 0 for v in ints): return f"{depth}-bit"       # 83-84
if all((v * scale).is_integer() for v in samples): return f"{depth}-bit"   # 88-89
```
Scenario: a pcm24 or float32 capture whose analysed window (default first 60 s) is all zeros (platform
silenced the capture, muted input, nothing plugged) prints `grid=16-bit`. CLAUDE.md calls a detected
16-bit grid conclusive, so this reads as "HAL delivered 16-bit" when nothing was measured. Reproduced on
silent pcm24 and silent float32: `grid=16-bit`, `silent=yes` on both channels. The `silent=yes` line is
the only hint. Fix: return `n/a (silent)` when every sample is zero; ideally require some minimum number
of non-zero samples. Confidence: high.

### I3 (A) Record tab states "Unprocessed" as a constant, whatever source was used
`ui/RecorderScreen.kt:59` and `:163`:
```kotlin
Text(FORMAT_LINE, ...)
private const val FORMAT_LINE = "48 kHz  ·  16-bit WAV  ·  Unprocessed"
```
`CaptureRecordFactory.candidateSources` (`:89-90`) makes AUTO fall back to VOICE_RECOGNITION when the
UNPROCESSED build throws. `started.sourceUsed` then says so, but only `ui/CaptureStatusPanel.kt:49`
(Diagnostics tab) shows it; nothing in `RecorderUiState.messages` mentions it. Scenario: fallback happens
(other phone, OS update), user records on the Record tab and is told "Unprocessed" while the processed
voice path is used. Breaks `docs/code-standards.md:17` ("Never display a requested value as if it were
measured") and `:22` (fallback "must be reported"). Not reachable on the reference S22 as measured
(UNPROCESSED is accepted there). Fix: build the line from `status.started?.sourceUsed`, add a warning
banner on fallback. Confidence: high on the code, trigger not observed on the device.

### I4 (D) No test for the guard that protects a file being recorded
`ui/RecordingsViewModel.kt:40-41`:
```kotlin
fun isBeingRecorded(session: RecordingSession): Boolean =
    session.files.any { file -> recordingPaths.any { it.endsWith("/" + file.displayName) } }
```
Pure function, zero references under `app/src/test`. It is the only thing stopping rename, trash, play,
select and "All" from touching the take in progress (`:123`, `:140`, `:150`, `:166`, `:172`). It matches
by string suffix against `CaptureStatus.filePaths`; a change in that path format (no leading directory,
a URI) makes it return false silently and the Library then offers Delete on the file being written. The
selection logic that depends on it (`toggleSelection`, `selectAll`, prune at `:100`,
`trashSelectedRequest` at `:148-150`) sits inside an `AndroidViewModel` and is also untested: a
regression there trashes sessions the user did not pick. Confidence: high (gap), no defect found today.

## Minor

### M1 (A) Whole Record screen recomposes ten times a second while recording
`ui/RecorderViewModel.kt:60` puts `framesWritten = metrics.framesWritten` into `RecorderUiState`;
`service/MetricsPublisher.kt:44` publishes every 100 ms. So `state` is a new object 10x/s and
`InputHeader(state)`, `SettingsPanel(state, actions)` (two segmented rows), `state.messages` (rebuilt
list, `RecorderUiState.kt:30`) all re-run, although `RecorderUiState.kt:11` says only the meters update
at that rate. Result: wasted CPU for the whole take on a phone that is powering the interface. The
displayed timer changes once a second. Fix: expose elapsed seconds (`distinctUntilChanged`) or pass
narrow parameters to the children. Same pattern, smaller: `RecordingsScreen.kt:94` passes the whole
`state` to every `SessionCard`, so all visible cards recompose every 200 ms during playback
(`PlaybackController.TICK_MS`). Confidence: high (code), cost not measured.

### M2 (C) Trailing chunk of 4 KB or more is analysed as audio
`scripts/analyze-wav.py:115-117`: `header_ok` needs `actual - declared < 4096`, else `usable = actual`.
A valid WAV with a large LIST/id3 chunk after `data` gets `header_ok=no` and the chunk bytes enter peak,
RMS, DC and grid. Reproduced: 14400 data bytes + 8192-byte LIST -> `duration_s=0.157` (real 0.100),
`dc=0.241812`, `peak_dbfs=-3.52` (real -6.43). App-written files have no trailing chunk; files converted
by other tools can. Fix: when `declared <= actual`, trust `declared` for the sample range and report the
mismatch separately. Confidence: high.

### M3 (C) Traceback on a truncated `fmt ` chunk
`scripts/analyze-wav.py:37-40`: `size >= 16` is checked but not `len(body)`; `struct.unpack` raises
`struct.error`, which `main` (`:148`) does not catch. Reproduced with a 24-byte file: Python traceback
instead of `error: ...`. Fix: check `len(body) < 16`, or catch `struct.error`. Confidence: high.

### M4 (A) Rename dialog and typed names are lost on rotation
`ui/RecordingsScreen.kt:58` `var renaming by remember { mutableStateOf<RecordingSession?>(null) }` and
`ui/NameDialog.kt:33` `remember(current) { mutableStateOf(TextFieldValue(...)) }`. The manifest has no
`configChanges`, so rotation recreates the activity: the Library rename dialog closes, and the
"Name this recording" dialog (driven by the view model) reopens with the default name, dropping what was
typed. Fix: `rememberSaveable` (title string for `renaming`, `TextFieldValue.Saver` for the field).
Confidence: high (not run on device).

### M5 (A) Segmented-button labels clip at large font sizes
`ui/RecorderScreen.kt:132`, `:148`, `ui/PlaybackOutput.kt:80`: `Text(label, maxLines = 1)` with no
`overflow` and no shrink. Three segments share about 370 dp; "Inst + Mic" has roughly 90 dp. At a system
font scale around 1.3 or more the label is cut mid-word with no ellipsis. Confidence: medium (estimated
from sizes, not rendered).

### M6 (A) Accessibility gaps on Library and meters
- `ui/RecordingsScreen.kt:116-121`: card is always clickable; outside selection mode the click does
  nothing but TalkBack announces an action. Picked state is only a border (`:122`), no `selected`
  semantics on the card.
- `:133` `Checkbox` has its own focus stop with no label ("checkbox, not checked").
- `:190-196` seek `Slider` has no content description.
- `:179` play button `Modifier.size(40.dp)`: 40 dp bounds; Compose's hit-test padding hides it for touch,
  not for accessibility scanners.
- `ui/LevelMeterBar.kt:43` `clickable(onClick = onClearClip)` has no `onClickLabel`; TalkBack does not
  say that the tap resets the clip lamp.
Confidence: medium (read from code, not run with TalkBack).

### M7 (E) `docs/system-architecture.md` statements that no longer match the code
- `:8-9` signal path says `AudioRecord (ENCODING_PCM_FLOAT, ...)`, and `:20` lists "float, PCM_32,
  PCM_24_PACKED". Default and recorder encoding is PCM_16 (`audio/CaptureConfig.kt:48`,
  `ui/RecorderSettings.kt:22`).
- `:51` "UNPROCESSED when PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED is "true", otherwise
  VOICE_RECOGNITION". Code tries UNPROCESSED regardless of the property and falls back only when the
  build throws (`CaptureRecordFactory.kt:33-43`, `:89-90`); `:20` of the same doc says it correctly.
- `:59` "At the WAV limit the writer stops ... file rotation is out of scope until after the Phase 05
  gate". Rotation exists and also triggers at the size limit (`audio/WavParts.kt:7-8`, roadmap phase 08).
- `:20`, `:33`, `:34` table rows have the wrong number of cells (render shifted).
Confidence: high.

### M8 (E) Smaller doc drift
- `CLAUDE.md:12` "the diagnostics screen stays as the second tab": it is the third
  (`ui/AppNavigation.kt:20-22`).
- `docs/development-roadmap.md:3` "Last updated: 2026-12-02" above rows dated 2026-12-03; phase 10 row
  says "Recordings tab" (now "Library").
- `ui/AppIcons.kt` comment says eight glyphs; there are ten.
Confidence: high.

### M9 (D) Other untested behaviour with consequences
- `scripts/analyze-wav.py` has no test at all, yet it is one of three allowed sources of format claims.
  I1, I2, M2, M3 would each be caught by a five-line fixture test.
- `CaptureRecordFactory.candidateSources` (pure): the AUTO order UNPROCESSED then VOICE_RECOGNITION is
  the one permitted fallback; nothing pins it.
- Take naming after Stop (`RecorderViewModel` `nameOnFinish` / `pendingName`): no test that a take
  stopped from the notification or by detach does not open the dialog, or that the dialog names the
  take just finished.

## Checked and sound
- `LazyColumn` key by title (`RecordingsScreen.kt:93`): titles come from `groupBy { it.name.session }`
  (`RecordingSessions.kt:62`), so they are unique. No collision.
- Selection mode: state in the view model, `BackHandler` only while selecting, recording session cannot
  be selected (`RecordingsViewModel.kt:166`, `:172`), delete skips it (`:150`).
- Meter values are read in the Canvas draw; meter flow is collected inside the Record tab lambda only.
- `RecordButton`: 88 dp, role Button, label follows state, disabled while stopping.
- No side effects in composition; toasts collected in `LaunchedEffect`. Tab choice is `rememberSaveable`.
- Manifest: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `RECORD_AUDIO`;
  service `foregroundServiceType="microphone"`, not exported; only the launcher activity is exported.
  No INTERNET, no storage permission.
- Autostart extras gated on `BuildConfig.DEBUG` before any read and on `LAUNCHED_FROM_HISTORY`
  (`MainActivity.kt:146-148`); extras in `docs/device-test-protocol.md` match `AutostartRequest`.
- Version pins equal CLAUDE.md (Gradle 8.7, AGP 8.5.2, Kotlin 2.0.20, BOM 2024.06.00, SDK 34/31).
- `.gitignore` and `git ls-files`: no `local.properties`, keystores, captures, build output, machine
  paths or secrets tracked. Release build is unminified and unsigned (no rules file needed).
- Script: WAVE_FORMAT_EXTENSIBLE, odd-size chunk padding, mono, pcm24, header-only and empty files give
  sane output; 8-bit and 64-bit float are rejected with a clear error.
- CLAUDE.md architecture map and commands match the tree on disk; 114 `@Test` methods counted.

## What was run
`python scripts/analyze-wav.py <file>` on 12 generated files in the session scratch directory (outside
the repo): silent pcm24, silent float32, positive-only clip pcm16, symmetric clip pcm16, pcm24 clean,
pcm24 + 8 KB trailing LIST, pcm8, header-only, empty, truncated fmt, 16-bit data in pcm24, extensible
pcm24. Outputs quoted in I1, I2, M2, M3.

## Unresolved questions
- I3: is VOICE_RECOGNITION fallback ever expected on the target phone? If not, the fix can be a banner only.
- M5 and M6 need a look on the device (font size at maximum, TalkBack); not verified here.
- The CLAUDE.md text injected into this session mentions `service/UsbKeepAwake`; the file on disk and
  the code do not. Reviewed against the file on disk.
- `NameDialog.kt:51` requests focus from a `LaunchedEffect` outside the dialog content. Could not tell
  from code whether the keyboard always opens; not reported as a defect.
