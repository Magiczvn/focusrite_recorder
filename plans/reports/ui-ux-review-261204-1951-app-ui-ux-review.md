# UI/UX review: Magicz Recorder (2026-12-04)

## Status
- 2026-12-04 20:20: P1 (1-4) and P2 (5-9) fixed on `feat/ui-redesign`; P3 left as is by the user. Quiet threshold set at -45 dBFS (idle mic read -48 on the device, not -54.5). Radial ring labels kept; Video shutter now follows the frameless Record button. Details in `docs/project-changelog.md`.

## Scope and method
- Covers the Record tab (halo rings, record button, hints), Settings, Video overlays and the Library, in `app/src/main/java/com/androidrecorder/capture/ui/`.
- Evidence:
  - Code at `feat/ui-redesign`, with the uncommitted 30 dp rings and radial labels.
  - S22 screenshots taken earlier today.
  - Contrast ratios computed from `AppTheme.kt` against the panel colour `#171B21`.
- Phone not on adb during the review, so the uncommitted 30 dp ring / radial label layout is unseen.
- Checklist used: ui-ux-pro-max priorities (accessibility, touch, layout, type/colour, motion, consistency).

## Findings (by priority)

### P1: fix soon

1. **The idle hint tells users to raise the gain on room noise.**
   - Where: `MeterState.kt:66-72`.
   - Any held peak above -60 dBFS gives "Low: raise the gain". The idle metering on the S22 showed -54.5 dBFS with nobody playing.
   - Risk: users crank the preamp on silence, then clip when they play.
   - Fix: add a "Quiet / play or sing to set the gain" state below about -50 dBFS (the measured mic noise peak, the same threshold as `PeakNormalizer.NO_SIGNAL_DBFS`). Keep "Low" for -50..-12.
2. **The target band is nearly invisible.**
   - Where: `GainHaloMeter.kt:125`.
   - Gold at 22% alpha measures 1.41:1 against unlit segments and 1.69:1 against the panel. WCAG 1.4.11 asks 3:1 for meaningful graphics.
   - The hint text "Aim for peaks in the tinted band" depends on it.
   - Fix: raise the alpha to about 0.45, or draw a thin gold tick or arc outside the ring at -12..-6.
3. **The ring readouts are small and rotated.**
   - Where: `GainHaloMeter.kt:66`, rings at `labelSmall` (11 sp).
   - The held dB is the number users act on while setting gain. Radial text (uncommitted change) reads at 40-50 degrees and has lost its unit.
   - Fix: also show the level in the hint line, e.g. "Mic · −45.0 dB · Low: raise the gain" in bodyMedium. The ring labels can then stay decorative.
4. **Reset clip has no accessibility path.**
   - Where: `GainHaloMeter.kt:86-91`.
   - The tap is a raw `detectTapGestures` on the canvas, so TalkBack users cannot reset a latched clip.
   - Fix: give the meter group `customActions = listOf("Reset clip on Inst", "Reset clip on Mic")`, the same pattern as `RecordingCard.kt:64`.

### P2: worth doing

5. **The two record buttons look different.**
   - Record tab: the button has no frame (`RecordButton.kt`).
   - Video tab: the shutter still has a 4 dp steel ring (`VideoOverlays.kt:106`), and its disc and square sizes differ (62/30 dp vs 80/60 dp).
   - Fix: share one composable, or match the sizes and pick one style.
6. **Record button state is not visible as text.**
   - The "Record / Stop / Stopping…" label was removed. "Stopping…" (it can take seconds on a long take) is now only in the content description.
   - Sighted users get no feedback between tapping Stop and the name dialog.
   - Fix: show "Stopping…" in the format line or hint area while `stopping`.
7. **The format line uses jargon.**
   - Where: `RecorderScreen.kt:135`.
   - "Unprocessed (requested)" means nothing to a musician; the source detail belongs in Diagnostics.
   - Fix: "48 kHz · 16-bit WAV · Raw input". Keep the fallback warning when the source differs, which already exists as a banner.
8. **Settings label "All" is ambiguous.**
   - Where: `SettingsScreen.kt:112`.
   - "All" next to "Inst + Mic" is unclear without reading the caption.
   - Fix: "Stereo + split".
9. **The Record tab leaves a large empty area under the panel.** With the smaller rings, about a third of the screen is blank on the S22 (screenshot rings6). Either centre the timer, rings and hints vertically, or let the rings use more width (the user tuned the sizes, so prefer centring).

### P3: noted, no action proposed

10. **All UI strings are hard-coded English in Kotlin.**
    - About 120 `Text("…")` literals, and `strings.xml` holds 5 entries.
    - The user works in Vietnamese. Localisation would need extraction to `strings.xml` first.
    - This is a product decision, not a defect.
11. **Unlit segments sit at 1.20:1 against the panel.** That is acceptable for "off" LEDs because the lit state carries the information, but the ring outline is faint on a dim screen.
12. **Motion is fine.**
    - Morph animations run 150-300 ms by default.
    - The REC blink is 800 ms and only while recording.
    - Compose follows the system animator scale, so "remove animations" is honoured.

## Checked and fine
- **Touch targets:** all at least 48 dp (record button 96 dp, gear and back are 48 dp `IconButton`s, video round buttons 52 dp, shutter 78 dp, play 48 dp).
- **Icon-only buttons:** each has a content description (Settings, Back, Cancel selection, Delete, video controls). The nav icons have null descriptions, but their visible labels cover it.
- **Colour is never the only signal:**
  - A clip shows the "CLIP" text plus the red outline.
  - Hints are words, not just colour.
  - The REC lamp has its text.
- **Text contrast on the panel:**
  - onSurfaceVariant 7.2:1.
  - Gold 10.7, Ember 6.6, Clip red 4.9 (just above 4.5).
  - onSurface 13.9.
- **Settings:** locked while recording and says so; segmented choices have captions.
- **Library:** multi-select has a custom "Select" action; delete goes through the system trash dialog.

## Unresolved questions
- Keep the radial ring labels once seen on the device, or return to tangent labels and move the dB value into the hint line?
- Should the Video shutter follow the frameless Record-tab style, or the other way round?
