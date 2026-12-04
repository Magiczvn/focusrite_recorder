# Settings screen, input choice, gain-halo meter

Status: implemented, device check pending (2026-12-04). Branch `feat/ui-redesign`.

User decisions (2026-12-04):
- Settings opens from a gear icon in the Record tab header; 4 tabs stay.
- Input choice: Inst, Mic or Both. Applies to audio and video takes.
- Meter: a circular halo like the Scarlett Solo 4th Gen gain halos, only for the selected input(s).
- Both keeps the three file layouts (Stereo, Inst + Mic, Both). Inst or Mic is always one mono WAV.

| Phase | File | Status |
|---|---|---|
| 01 | [phase-01-settings-and-input-choice.md](phase-01-settings-and-input-choice.md) | done |
| 02 | [phase-02-gain-halo-meter.md](phase-02-gain-halo-meter.md) | done |

Key constraints:
- The capture stays stereo (asking the framework for mono downmixes both inputs). Picking an input selects
  a channel when the file is written, through the existing `OutputFile.sourceChannel` path.
- Phantom power off by default; no playback through the Scarlett.
- Settings are locked while a capture is active (`canChangeSettings`).
