# USB Capture Harness (Android)

Android app that records from a class-compliant USB audio interface without the quality loss of the stock recorder.
Reference hardware: Focusrite Scarlett Solo 4th Gen (UAC2, 2 in: ch1 = Input 1 Inst/line jack, ch2 = Input 2 mic XLR) on Samsung Galaxy S22 Ultra.

## Current decision

**Phase 05 gate (2026-12-02):** Path A is viable as a clean 16-bit/48 kHz two-channel recorder. The HAL gives apps at most 16-bit/48 kHz on this phone.

- **Path A (chosen 2026-12-02):** capture through the Android audio stack with `AudioRecord`, UNPROCESSED source, lossless WAV. Milestone 2 turns the harness into a full recorder.
- **Path B (deferred, may be revisited):** userspace UAC2 driver over usbdevfs/libusb for 24-bit or native high rates. The user decided to stay on Path A for now. Do not write NDK code unless the user reopens this. Prerequisites if it is reopened: move the project to a path without spaces, install NDK and CMake.
- The measurement harness (Milestone 1) is complete; the diagnostics screen stays as the last tab, after Record, Video and Library.

Active plan: `plans/261202-1925-path-a-full-recorder/plan.md` (Milestone 2). In progress: `plans/261203-1659-in-app-video-recording/plan.md` (Milestone 3, in-app video, kept apart from audio recording). Milestone 1 plan: `plans/261202-1303-usb-capture-harness-app/plan.md`. Work one phase at a time and tick its todo list.

## Assumptions and what Phase 05 measured

Measured 2026-12-02 on SM-S908E, Android 16, One UI 8 (`plans/reports/measurement-261202-1830-GH-04-path-a-s22-ultra.md`):

1. **No:** the HAL does not deliver more than 16-bit to the app. Audio policy always opens `primary input` (PCM_16, at most 48 kHz) for app `AudioRecord`s. That held for float, PCM_32 and PCM_24_PACKED requests, and for stereo and index channel masks. A `hifi_input` port (PCM_32, 44.1 to 192 kHz) exists and exactly matches those requests, but it is never opened.
2. **No:** rates above 48 kHz are not delivered natively. 96 and 192 kHz requests run the HAL at 48 kHz and are upsampled.
3. **Partly:** UNPROCESSED is not advertised by the platform. It is accepted and routes to USB, with no processing visible.
4. **The stock recorder processes and degrades USB input.** It uses the MIC source (DC removed), downmixes both inputs to mono and encodes AAC. AGC could not be assessed without a steady tone.
5. **Yes:** the phone powers the Scarlett for 10 minutes with phantom off. No drops, no device loss.

If the Scarlett is plugged in but missing from `dumpsys media.audio_policy`, reboot the phone (see the report).

**Playback through the Scarlett breaks its USB audio path (found 2026-12-03).** The first output stream to the Scarlett plays, but once it goes to standby (pause, end of file) the next stream start fails. If nothing holds the device, the kernel's 2 s USB autosuspend (`/sys/bus/usb/devices/2-1/power`, `control=auto`) then fails and the device leaves the bus (`UsbHostManager: Removed device`) with its LED still on. If the device is kept resumed (an open usbfs handle, tried and removed), it stays on the bus but every USB stream start fails with `AGM ... Error:-131` and retries every ~50 ms: playback is silent and `AudioRecord` delivers about 28% of real-time frames (the timer crawls, the file is short). Only a replug recovers either state. Capture alone is fine: capture, stop, capture again works with or without autosuspend. So playback defaults to the phone speaker, the interface option carries a warning, and nothing keeps the device awake (a visible drop is better than silently short files). System sounds routed to the Scarlett can trigger the same fault.

**Default hardware condition: 48V phantom power is OFF.** All development, tests and measurements assume phantom off unless a case says otherwise. Phantom-on is an optional extra case, never a prerequisite or a blocker.

## Toolchain

Detected on 2026-12-02. Nothing is on PATH; use the full paths.

- JDK 17: `D:\Tools\android-build\jdk`. Set `JAVA_HOME` to it for every Gradle command.
- Do not use Android Studio's bundled JBR (`C:\Program Files\Android\Android Studio\jbr`, Java 25): Gradle 8.7 cannot run on it. In Android Studio set Settings > Build Tools > Gradle > Gradle JDK to the JDK 17 above.
- SDK: `D:\Tools\android-build\sdk` (platform `android-34`, build-tools `34.0.0`, platform-tools 37.0.3). `local.properties` points at it and is untracked.
- adb: `D:\Tools\android-build\sdk\platform-tools\adb.exe`.
- Pins: Gradle 8.7, AGP 8.5.2, Kotlin 2.0.20, Compose BOM 2024.06.00, `compileSdk`/`targetSdk` 34, `minSdk` 31 (`gradle/libs.versions.toml`). Android Studio 2026.2.2 has not installed its own SDK. Moving past SDK 34 means installing a newer platform and raising Gradle, AGP and AndroidX together.
- The project path contains a space (`Android Recorder`). Quote it everywhere. The NDK does not build from paths with spaces, so Path B requires moving the project first (then point `usbCapture.dir` in the chord app's `android/local.properties` at the new path).
- A local hook blocks tool access to any path containing `build`. Read Gradle results from the console output, not from `app/build/reports`.

Commands (PowerShell, from the project root):

```powershell
$env:JAVA_HOME = 'D:\Tools\android-build\jdk'
.\gradlew.bat assembleDebug          # compile; run after every code change
.\gradlew.bat testDebugUnitTest      # JVM unit tests
.\gradlew.bat lintDebug              # before committing
python -m unittest discover -s scripts  # analyze-wav.py tests (generated WAVs)
.\gradlew.bat installDebug           # needs the phone attached with USB debugging
```

## Architecture (`app` + `usb-capture` library)

`usb-capture/` is an Android library holding `audio/`, `service/` (with `CaptureConnection`), `playback/` and `storage/`, packages unchanged (`com.androidrecorder.capture.*`, resource namespace `com.androidrecorder.usbcapture`). Its manifest carries `CaptureService` and the microphone/notification permissions; the notification opens the host app's launcher activity and its strings can be overridden by the host. The HopAmSieuChuan chord app consumes it from this checkout through a Gradle composite build (`includeBuild`), so a change here is a change there: keep the library free of `app` and UI code, build both apps after changing it, and treat its public API as shared.

```
MainActivity, RecordPermissionRequester, CameraPermissionRequester, ShareIntents, DebugAutostartIntent
audio/    UsbCaptureEngine, SilenceWatch, PcmBlockReader, WavWriter, WavParts, WavTrack, WavHeader, WavHeaderReader, UsbInputDevices, LevelMeter, InputMonitor, ChannelLevels, PeakNormalizer, CaptureEvent
service/  CaptureService (foreground, type microphone), CaptureSessionFiles, CaptureConnection
playback/ PlaybackController (one MediaPlayer), PlaybackOutput (speaker / Bluetooth / interface routing, saved choice)
storage/  RecordingStore (MediaStore, Recordings/UsbCapture), RecordingRepository, RecordingSessions, TakeName, VideoStore (Movies/UsbCapture), VideoLibrary, TakeWavRewriter, AudioTakeShaper, WavStreams
video/    CameraController, SurfaceVideoEncoder, VideoEncoderSession, VideoTake, TakeTimeline, PcmSource, AacEncoder, VideoMuxer, TakeFinisher, TakeReport
ui/       VideoScreen/ViewModel, VideoOverlays, TakeCountdown, VideoTakeAudio, VideoLibraryViewModel/List, VideoTakeCard, PlaybackRow, AppTheme, AppIcons, AppNavigation, Notices, NameDialog, RecorderScreen/ViewModel, TakeEnd, TakeShapeNotice, RecordButton, GainHaloMeter, SettingsScreen, RecordingsScreen/ViewModel/UiState, RecordingCard, RecordingsHeader, PlaybackOutputSelector, MeterState, LiveMeter, RecorderSettings, DiagnosticsScreen/ViewModel
```

Details and data flow: `docs/system-architecture.md`. Conventions: `docs/code-standards.md`.

## Invariants

- The capture thread never does file I/O, allocation-heavy work or logging per block. It reads and hands off to a bounded queue; a full queue increments `droppedBlocks`, it never blocks.
- Never record silently from the built-in mic. If `routedDevice` is not the requested USB device, emit `routing_changed` with `matchesRequested=false` and show it in the UI. The built-in mic records only through `CaptureService.startBuiltInMicCapture`, which a host app calls when its user chose that source; nothing falls back to it.
- Every claim about format, sample rate or bit depth comes from `dumpsys` output, the `device_format` event or `scripts/analyze-wav.py`, never from what the app requested. `AudioRecord.getSampleRate()` returns the requested value and proves nothing.
- WAV headers are rewritten periodically so a killed process leaves a readable file.
- No `INTERNET` permission. No storage permissions; files go through MediaStore.
- Debug-only automation hooks (intent extras that start a capture) must be gated on `BuildConfig.DEBUG` before any extra is read, and must not fire on reopen from Recents.
- A file is final only when `CaptureStatus.fileIsFinal` says so; never infer it from the phase alone.

## Verifying on the device

The agent cannot hear audio. The feedback loop is: install, capture, read logs, pull the file, analyze it. Full procedure and the decision table are in `docs/device-test-protocol.md`.

```powershell
Set-Alias adb 'D:\Tools\android-build\sdk\platform-tools\adb.exe'
adb logcat -s UsbCapture:*                                   # structured events, key=value
adb shell dumpsys media.audio_flinger                        # authoritative HAL input format, while recording
adb pull /sdcard/Recordings/UsbCapture/<file>.wav .\captures\
python scripts\analyze-wav.py .\captures\<file>.wav
```

`scripts/analyze-wav.py` reports the effective bit-depth grid, per-channel peak/RMS/DC, clipping, digital silence and header consistency. A detected 16-bit grid is conclusive. No grid is not proof of 24-bit capture (resampling or gain hides it), so `dumpsys` stays the authority.

Without a phone attached, only compile, unit tests and lint can be verified. Say so in the report instead of claiming the capture path works.

## Docs to keep current

`docs/development-roadmap.md` (phase status), `docs/project-changelog.md` (changes), `docs/system-architecture.md` (when structure changes). Measurement results go in `plans/reports/`.
