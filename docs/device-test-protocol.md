# Device Test Protocol

Purpose: decide with measurements whether Path A is good enough on the S22 Ultra, or whether Path B is needed. The `adb` commands below were written before a device was available and have not been run yet; correct them here when they are first used.

## Setup

1. Phone: enable Developer options and USB debugging.
2. Debugging and the Scarlett both need the USB-C port. Use wireless debugging (`adb pair`, `adb connect`) so the port is free for the interface, or a hub that passes both.
3. Signal source: a steady, repeatable input on ch1 (for example a 1 kHz tone from a phone speaker into the mic, or a line source). Leave ch2 unplugged.
4. Record the One UI / Android version and the Scarlett firmware version in the report.
5. 48V phantom power stays OFF for every case unless the case says otherwise. This is the project default.

## Per-capture procedure

From Git Bash, set `MSYS_NO_PATHCONV=1` or `adb pull /sdcard/...` gets a Windows path. If the Scarlett is plugged in but absent from `dumpsys media.audio_policy` (logcat: `APM failed to make available device`), reboot the phone.

Keep the phone unlocked with the screen on: an autostart request waits at most 10 s for the app to be in the foreground and is then dropped. A debug build is required (`.\gradlew.bat installDebug`).


```powershell
adb logcat -c
adb shell am start -n com.androidrecorder.capture/.MainActivity --ez autostart true --ei rate 48000 --es source unprocessed --ei seconds 10
#   optional: --ei deviceId <id>  --es encoding pcm_16|float|pcm_32|pcm_24_packed (default pcm_16)  --es layout stereo|index  --es output stereo|split|both (default stereo)  --ei partMinutes <1..1440> (default: parts only at the WAV limit)
adb shell dumpsys media.audio_policy > capturesudiopolicy-<case>.txt   # while recording: "Inputs" shows the opened profile
adb shell dumpsys media.audio_flinger > captures\dumpsys-<case>.txt     # while recording
adb logcat -d -s UsbCapture:* > captures\log-<case>.txt
adb pull /sdcard/Recordings/UsbCapture/<file>.wav captures\
python scripts\analyze-wav.py captures\<file>.wav
ffmpeg -i captures\<file>.wav -lavfi showspectrumpic=s=1024x512 captures\<file>.png
```

In the dumpsys output, find the input (record) thread whose device is the USB interface and note its sample rate, format (`AUDIO_FORMAT_PCM_16_BIT`, `PCM_24_BIT_PACKED`, `PCM_32_BIT`, `PCM_FLOAT`) and channel count. That is the authoritative HAL format. The `device_format` line in the app log comes from `AudioRecordingConfiguration` and is expected to agree, but that is unverified on One UI; record both and note any disagreement.

## Matrix

| Case | Requested rate | Source | Notes |
|---|---|---|---|
| A1 | 48000 | UNPROCESSED | baseline |
| A2 | 44100 | UNPROCESSED | |
| A3 | 96000 | UNPROCESSED | spectrum should show content above 24 kHz only if not resampled |
| A4 | 192000 | UNPROCESSED | |
| A5 | 48000 | VOICE_RECOGNITION | |
| A6 | 48000 | MIC | look for AGC: level drifting on a steady tone |
| S1 | n/a | Samsung Voice Recorder, highest quality | convert with `ffmpeg -i x.m4a x.wav` before analysing |
| P1 | 48000 | UNPROCESSED, 10 min | dropouts, `droppedBlocks`, `device_lost` |
| P2 | 48000 | UNPROCESSED, cable pulled mid-capture | file must still open and be analysable |
| P3 (optional) | 48000 | UNPROCESSED, 48V phantom on, 10 min | only if a condenser mic will be used; not required for the gate |

For each case record: HAL format and rate from dumpsys, `routedDevice` from the log, analyzer output, `droppedBlocks`.

## Reading the analyzer

- `grid=16-bit`: every sample sits on the 16-bit grid. The chain reduced the capture to 16-bit. Conclusive.
- `grid=24-bit`: samples sit on the 24-bit grid and not the 16-bit one. Consistent with true 24-bit capture.
- `grid=none`: not conclusive. Resampling or gain in float destroys the grid. Rely on dumpsys.
- `silent=yes` on ch1: wrong routing or muted input. On ch2 with nothing plugged in, expected to be near silent but usually not digital zero.
- `clipped>0`: lower the Scarlett gain and repeat.
- `header_ok=no`: the header size does not match the file; expected only for P2 before recovery.

## Decision

| Finding | Decision |
|---|---|
| HAL delivers 24-bit or float at 48 kHz, A1 clean, no dropouts | Path A is viable. Continue to the full recorder. |
| HAL delivers 16-bit only | Path A cannot beat 16-bit. Go to Path B if 24-bit matters. |
| 96/192 kHz requested but resampled, and high rates are required | Path B. |
| A1 and S1 are indistinguishable apart from AAC vs WAV, and lossless is not needed | Stop. Use the stock recorder or any WAV recorder. |
| Dropouts or device loss in P1 (phantom off) | Check `droppedBlocks` and the log first; if the device itself dropped, retest with a PD hub. |
| Dropouts only in P3 (phantom on) | Power issue, not a software-path issue: use a PD hub. Does not affect the gate. |

Write the results to `plans/reports/measurement-<date>-path-a-s22-ultra.md` and update `docs/development-roadmap.md`.
