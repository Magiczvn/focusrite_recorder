# Phase 14: Mux - WAV to AAC and remux into the final MP4

## Context links
- [plan.md](plan.md), `audio/WavHeaderReader.kt`, `audio/WavParts.kt`

## Overview
Priority: high | Status: Not started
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
- [ ] PcmSource + tests (parts, mono pairs)
- [ ] AacEncoder
- [ ] VideoMuxer with offset and orientation
- [ ] Failure path keeps inputs
- [ ] Device check: final MP4 plays in Gallery with sound; `ffprobe` shows H.264 + AAC stereo 48 kHz; duration matches

## Success criteria
`ffprobe` on the pulled MP4 shows both tracks, durations within 1 frame; analyze-wav on the kept WAV unchanged from a Record-tab take.

## Risk assessment
- MediaMuxer on a pending MediaStore fd: use `openFileDescriptor("rw")`; test on the device early.
- Storage doubles during muxing (silent MP4 + final MP4 + WAV): check free space before starting and warn.

## Security considerations
No new permissions; all files through MediaStore.

## Next steps
Phase 15.
