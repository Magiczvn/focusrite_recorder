# Phase 05: On-device measurement and Path A/B gate

## Context Links
- [plan.md](plan.md), `docs/device-test-protocol.md`, `CLAUDE.md` (Unverified assumptions)

## Overview
- Priority: P0 (the reason the harness exists)
- Status: Complete (2026-12-02). Path A viable at 16-bit/48 kHz
- Run the protocol matrix on the S22 Ultra with the Scarlett Solo 4th Gen and decide Path A or Path B.

## Key Insights
- `dumpsys media.audio_flinger` is the authority for HAL format; the analyzer's grid check confirms a 16-bit reduction but cannot prove 24-bit.
- The Scarlett occupies the USB-C port, so `adb` has to run over Wi-Fi or through a hub.
- The user must be present: plugging hardware, feeding a test signal and pulling the cable cannot be automated.
- 48V phantom is off by default for the whole matrix (project default, see `CLAUDE.md`).

## Requirements
- Functional: every matrix case captured, with dumpsys, log, WAV, analyzer output and spectrogram saved under `captures/`.
- Non-functional: results reproducible; each of the five unverified assumptions answered with evidence or marked still open.

## Architecture
No new code expected. Fixes to the harness found during measurement go back into the relevant phase files.

## Related Code Files
- Create: `plans/reports/measurement-<date>-path-a-s22-ultra.md`
- Modify: `docs/device-test-protocol.md` (correct any adb command that did not work), `docs/development-roadmap.md`, `docs/project-changelog.md`, `CLAUDE.md` (replace assumptions with findings)

## Implementation Steps
1. Set up wireless debugging; confirm `adb devices` with the Scarlett plugged in.
2. Run cases A1-A6 with the debug autostart intent; capture dumpsys during each.
3. Record S1 with Samsung Voice Recorder from the same source; convert and analyse.
4. Run P1 (10 minutes, phantom off) and P2 (cable pulled). P3 (phantom on) is optional.
5. Fill the results table; apply the decision table from the protocol.
6. Write the report, update the roadmap, and replace the assumptions in `CLAUDE.md` with what was measured.

## Todo List
- [x] adb over Wi-Fi working with the interface attached
- [x] A1-A6 captured and analysed (plus E1-E4, I1-I3)
- [x] S1 comparison
- [x] P1 and P2
- [x] Report written
- [x] Decision recorded; docs and `CLAUDE.md` updated

## Success Criteria
A written decision (Path A viable / Path B needed / stock recorder sufficient) backed by dumpsys output and analyzer results for each case.

## Risk Assessment
- dumpsys output format on One UI differing from the protocol's description: save the raw output and document how to read it.
- Unstable test signal making A6 vs S1 comparisons meaningless: use a steady tone and identical gain.
- Wireless debugging dropping when the screen locks: keep the screen on during runs.

## Security Considerations
Captures may contain room audio; `captures/` is git-ignored.

## Next Steps
Milestone 2 as chosen by the gate (see `docs/development-roadmap.md`).
