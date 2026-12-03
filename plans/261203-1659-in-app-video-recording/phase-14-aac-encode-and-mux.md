# Phase 14: Mux - WAV to AAC and remux into the final MP4

## Context links
- [plan.md](plan.md), `audio/WavHeaderReader.kt`, `audio/WavParts.kt`

## Overview
Priority: high | Status: Complete 2026-12-03 (159 JVM tests, lint; device check passed)
After stop, encode the WAV to AAC-LC (stereo, 48 kHz, 256 kb/s) with `MediaCodec` and write a new MP4 with `MediaMuxer` holding the camera's video track and the AAC track, shifted by the Phase 13 offset. Keep the WAV next to it.

## Key insights
- Post-stop muxing keeps encoders off the capture path and leaves video + WAV usable if muxing fails.
- Rotated WAV parts (Phase 08) must be read as one continuous stream; mono-split takes need the two mono files interleaved back to stereo.
- Offset handling: audio earlier than the first frame -> drop leading audio samples; audio later -> start the audio track at a positive PTS.

## Requirements
- Functional: progress indicator, cancel, retry from the Library if it failed; the silent intermediate MP4 is deleted only after the final one is finalised.
- Non-functional: runs in a coroutine on `Dispatchers.Default`; a 10-minute take muxes in under ~1 min on the S22 (to measure).

## Architecture
`video/AacEncoder.kt` (PCM16 -> AAC frames, MediaCodec async) -> `video/VideoMuxer.kt` (MediaExtractor on the silent MP4 + AAC samples -> MediaMuxer into a MediaStore pending item). Orchestrated by `VideoTake` after STOPPING.

## Related code files
- Create: `video/AacEncoder.kt`, `video/VideoMuxer.kt`, `video/PcmSource.kt` (reads WAV parts, interleaves mono pairs)
- Modify: `video/VideoTake.kt`, `ui/VideoScreen.kt`

## Implementation steps
1. `PcmSource` over WAV parts; JVM tests with generated WAVs.
2. `AacEncoder` with correct PTS from sample count, end-of-stream handling.
3. `VideoMuxer`: copy video samples, write AAC samples with the offset; set orientation hint from the camera.
4. Wire into `VideoTake`; failure keeps both inputs and reports the error.
5. Library-side retry hook (UI in Phase 16).

## Todo list
- [x] Camera records to app-private `no_backup/video-takes/<take>.mp4` (CameraX `FileOutputOptions`); the final `Movies/UsbCapture/<take>.mp4` is created pending and published after the mux, so only one MP4 per take is ever visible
- [x] Video takes record one stereo WAV with no timed parts (`OutputMode.STEREO`, `partMinutes = null`), so no mono interleave is needed (dropped from scope); size-limit parts are still read in order
- [x] PcmSource + 7 tests (parts as one stream, unfinished header, skip across parts, empty parts, refuses float / mixed rates / no audio)
- [x] AacEncoder: pull-based, AAC-LC 256 kb/s, PTS from the frame count
- [x] VideoMuxer: video and AAC written in timestamp order, orientation hint from the track's rotation, sound past the last frame dropped, `audioLeadUs` (0 until phase 15)
- [x] TakeFinisher: with sound, else video alone with the reason, else keep the camera file for a retry; the WAV is only read. TakeReport + 4 tests for the toast
- [x] Device check on the S22 (2026-12-03), take `261203-202230`, 32 s: mux 3.7 s; MP4 H.264 High 1920x1080 rotation -90 + AAC-LC 48 kHz stereo 256 kb/s, both start at 0, video 32.09 s, audio 31.49 s; `is_pending=0`; the camera file is gone; WAV unchanged (31.44 s, 16-bit, header consistent). AAC levels match the WAV per channel (ch1 peak -78 / RMS -91.5 vs -76 / -90; ch2 -62.4 / -81.8 vs -62.7 / -81.7), so channel order is kept. Only the noise floor was recorded (no source plugged in); playback in Gallery was not checked by ear.

## Success criteria
`ffprobe` on the pulled MP4 shows both tracks (audio is shorter by the capture start latency until phase 15 sets the offset); analyze-wav on the kept WAV unchanged from a Record-tab take.

## Risk assessment
- MediaMuxer on a pending MediaStore fd: use `openFileDescriptor("rw")`; test on the device early.
- Storage doubles during muxing (silent MP4 + final MP4 + WAV): check free space before starting and warn.

## Security considerations
No new permissions; all files through MediaStore.

## Next steps
Phase 15.
