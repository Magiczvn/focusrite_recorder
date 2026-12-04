# Phase 02: gain-halo meter

Priority: high. Status: pending.

## Design
- `GainHaloMeter` (new file) replaces `LevelMeterBar`/`MeterScale` on the Record tab.
- It is a 270° ring of LED segments around the centre, like the halos around the Solo 4th Gen gain knobs.
  - Segments run from -60 to 0 dBFS. Green up to -6, amber up to -2, red above.
  - The peak-hold segment is shown bright.
  - The target band (-12 to -6) is tinted when unlit.
- Clip latch: the whole ring outline turns red and the centre shows CLIP. Tapping resets it, as before.
- The centre shows the input label and the held dB. The gain hint text sits under the ring.
- Inputs shown:
  - Input Both: two rings side by side.
  - Inst or Mic: one larger ring, showing that channel's meter.
- `LevelMeterBar.kt` is deleted once nothing uses it.

## Todo
- [x] GainHaloMeter composable
- [x] Record tab shows the rings of the selected input(s)
- [x] Remove LevelMeterBar

## Success
- Build and lint pass.
- On the device, the ring follows the voice on the mic and turns red on clip. A tap resets the clip.
