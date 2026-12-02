# Phase 11: FLAC export (optional)

## Context Links
- [plan.md](plan.md), [phase-10](phase-10-recordings-list-and-playback.md)

## Overview
- Priority: P3. Status: Not started; may be dropped.
- Export a WAV recording to lossless FLAC (about 40-50 % smaller), saved next to the original.

## Key Insights (to verify before coding)
- Android ships a FLAC encoder (`MediaCodec` `audio/flac`), but `MediaMuxer` cannot write a `.flac` container. The encoder's codec-config output is expected to carry the `fLaC` marker and STREAMINFO, so the file would be the config bytes followed by the encoded frames, with STREAMINFO (total samples, MD5) patched at the end. This has to be confirmed on the S22 before the phase is planned in detail.
- Fallback: a small pure-Kotlin FLAC encoder (fixed predictors plus Rice coding) is feasible for 16-bit and fully testable on the JVM, but it is more code to own.

## Requirements
- Export one file or a whole session. The export runs off the main thread with progress and cancel, and the source WAV is never modified.
- The output decodes bit-exactly to the source (verified with `ffmpeg -i x.flac -f s16le` against the WAV data).

## Architecture
To be decided after a spike: `FlacExporter` built on either `MediaCodec` or a Kotlin encoder.

## Related Code Files
- Create: `audio/FlacExporter.kt` (or encoder), tests
- Modify: `RecordingsScreen.kt` (export action)

## Implementation Steps
1. Spike: encode 10 s with `MediaCodec` on the device; inspect the output bytes and the codec-config buffer.
2. Choose MediaCodec or the Kotlin encoder and record the reason.
3. Implement, check bit-exactness, add to the list.

## Todo List
- [ ] Spike and decision
- [ ] Exporter (tests)
- [ ] UI action
- [ ] Bit-exact check on the device files

## Success Criteria
FLAC output decodes bit-exactly to the source WAV, and its size is clearly smaller.

## Risk Assessment
- The `MediaCodec` FLAC output format is undocumented: hence the spike first.

## Security Considerations
None new.

## Next Steps
End of Milestone 2.
