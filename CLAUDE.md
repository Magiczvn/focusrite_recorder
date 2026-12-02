# USB Capture Harness (Android)

Android app that records from a class-compliant USB audio interface without the quality loss of the stock recorder.
Reference hardware: Focusrite Scarlett Solo 4th Gen (UAC2, 2 in: ch1 mic XLR, ch2 Inst) on Samsung Galaxy S22 Ultra.

## Current decision

- **Path A (active):** capture through the Android audio stack with `AudioRecord`, raw source, lossless float WAV.
- **Path B (deferred):** userspace UAC2 driver over libusb, bypassing the Android stack. Only start it if the Phase 05 measurement says Path A is insufficient. Do not write NDK/libusb code before that gate.
- The first deliverable is a **measurement harness**, not a finished recorder: one screen that records and reports what the device actually delivered. No recordings list, playback, FLAC export or channel splitting until the gate is passed.

Active plan: `plans/261202-1303-usb-capture-harness-app/plan.md`. Work one phase at a time and tick its todo list.

## Unverified assumptions (measure, do not assert)

Nothing below has been confirmed on the S22 Ultra. Treat each as a question Phase 05 answers.

1. The Samsung USB HAL delivers more than 16-bit on capture.
2. Sample rates above 48 kHz reach the app without resampling.
3. `AudioSource.UNPROCESSED` is supported and is honoured for USB input.
4. The stock Samsung recorder applies AGC or noise suppression to USB input.
5. The phone powers the Scarlett with 48V phantom on, without dropouts.

## Toolchain

Not installed when this file was written (2026-12-02): Android Studio / Android SDK / adb were absent. Phase 01 step 1 detects the real paths and replaces this block.

- JDK: use the JBR bundled with Android Studio (expected `C:\Program Files\Android\Android Studio\jbr`). No system `java` on PATH.
- SDK: expected `%LOCALAPPDATA%\Android\Sdk`; `adb` is at `platform-tools\adb.exe` and is not on PATH.
- The project path contains a space (`Android Recorder`). Quote it everywhere. The NDK does not build from paths with spaces, so Path B requires moving the project first.

Commands (PowerShell, from the project root, once Phase 01 is done):

```powershell
.\gradlew.bat assembleDebug          # compile; run after every code change
.\gradlew.bat testDebugUnitTest      # JVM unit tests
.\gradlew.bat lintDebug              # before committing
.\gradlew.bat installDebug           # needs the phone attached with USB debugging
```

## Architecture (single `app` module)

```
audio/    UsbCaptureEngine, WavFloatWriter, UsbInputDevices, LevelMeter, CaptureEvent
service/  CaptureService (foreground, type microphone)
storage/  RecordingStore (MediaStore, Recordings/UsbCapture)
ui/       DiagnosticsScreen, DiagnosticsViewModel
```

Details and data flow: `docs/system-architecture.md`. Conventions: `docs/code-standards.md`.

## Invariants

- The capture thread never does file I/O, allocation-heavy work or logging per block. It reads and hands off to a bounded queue; a full queue increments `droppedBlocks`, it never blocks.
- Never record silently from the built-in mic. If `routedDevice` is not the requested USB device, emit `routing_mismatch` and show it in the UI.
- Every claim about format, sample rate or bit depth comes from `dumpsys` output or `scripts/analyze-wav.py`, never from what the app requested.
- WAV headers are rewritten periodically so a killed process leaves a readable file.
- No `INTERNET` permission. No storage permissions; files go through MediaStore.
- Debug-only automation hooks (intent extras that start a capture) must be gated on `BuildConfig.DEBUG`.

## Verifying on the device

The agent cannot hear audio. The feedback loop is: install, capture, read logs, pull the file, analyze it. Full procedure and the decision table are in `docs/device-test-protocol.md`.

```powershell
adb logcat -s UsbCapture:*                                   # structured events, key=value
adb shell dumpsys media.audio_flinger                        # authoritative HAL input format, while recording
adb pull /sdcard/Recordings/UsbCapture/<file>.wav .\captures\
python scripts\analyze-wav.py .\captures\<file>.wav
```

`scripts/analyze-wav.py` reports the effective bit-depth grid, per-channel peak/RMS/DC, clipping, digital silence and header consistency. A detected 16-bit grid is conclusive. No grid is not proof of 24-bit capture (resampling or gain hides it), so `dumpsys` stays the authority.

Without a phone attached, only compile, unit tests and lint can be verified. Say so in the report instead of claiming the capture path works.

## Docs to keep current

`docs/development-roadmap.md` (phase status), `docs/project-changelog.md` (changes), `docs/system-architecture.md` (when structure changes). Measurement results go in `plans/reports/`.
