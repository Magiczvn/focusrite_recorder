# Phase 05 measurement: Path A on S22 Ultra (A1-A6)

Date: 2026-12-02 | Device: SM-S908E, Android 16 (SDK 36), One UI 8.0, build S908EXXSEGZH4 | Interface: Scarlett Solo 4th Gen (1235:8218), phantom off, nothing on ch1, signal on ch2 (Inst) | adb over Wi-Fi | Raw data: `captures/` (git-ignored).

Status: complete (A1-A6, E1-E4, I1-I3, P1, P2, S1; P3 optional, not run). Gate: Path A viable at 16-bit/48 kHz; see "Gate".

## Attach failure before reboot

First attach: USB enumerated with null string descriptors (`manufacturer_name=null`, `product_name=null`); `AS.AudioDeviceInventory: APM failed to make available device 0x4000 / 0x80001000 ... error=1`, preceded by `AudioSystem-JNI: Failed to read from parcel: UNEXPECTED_NULL`. No USB device in audio policy; no app could capture. A replug did not help. After a phone reboot the strings read correctly ("Focusrite" / "Scarlett Solo 4th Gen") and the device registered. Likely cause: null device name rejected on the Android 16 AIDL path. Root cause of the null strings unknown (enumeration timing or power suspected). Operational rule: if the app shows "No USB audio input attached" while the Scarlett is plugged in, check `dumpsys media.audio_policy` and reboot.

## Device as declared to audio policy

`USB Device In` (card=1;device=0): `PCM_32_BIT`, 44.1/48/88.2/96/176.4/192 kHz, 1-4 channel index masks. Input mix ports that can serve it (primary module):

| Mix port | Format | Rates |
|---|---|---|
| `primary input` | PCM_16_BIT | up to 48 kHz |
| `mmap_no_irq_in`, `voip_tx` | PCM_16_BIT | up to 48 kHz |
| `hifi_input` | PCM_32_BIT, dynamic | 44.1-192 kHz |

## Results (app requests ENCODING_PCM_FLOAT, stereo)

| Case | Requested | HAL (dumpsys) | `device_format` | Grid | ch2 peak / RMS dBFS | Dropped | Header |
|---|---|---|---|---|---|---|---|
| A1 | 48k UNPROCESSED | 48k PCM_16, 2 ch | 48k PCM_16BIT | 16-bit | -18.7 / -42.2 | 0 | ok |
| A2 | 44.1k UNPROCESSED | 44.1k PCM_16 | 44.1k PCM_16BIT | 16-bit | -49.7 / -65.4 | 0 | ok |
| A3 | 96k UNPROCESSED | **48k** PCM_16 | 48k PCM_16BIT | 24-bit* | -39.8 / -61.5 | 0 | ok |
| A4 | 192k UNPROCESSED | **48k** PCM_16 | 48k PCM_16BIT | 24-bit* | -50.8 / -67.5 | 0 | ok |
| A5 | 48k VOICE_RECOGNITION | 48k PCM_16 | 48k PCM_16BIT | 16-bit | -7.7 / -60.8 | 0 | ok |
| A6 | 48k MIC | 48k PCM_16 | 48k PCM_16BIT | 16-bit | -38.0 / -59.6 | 0 | ok |

\* Grid broken by 48 to 96/192 kHz upsampling in the framework, not real 24-bit (the caveat in the protocol, confirmed). ch2 levels differ because the signal was not a steady tone; level comparison across cases is not meaningful.

ch1 (mic, nothing connected, phantom off): peak about -76 dBFS, RMS about -90 dBFS in every case except A6 (-68.7 / -86.2). A6 also shows DC exactly 0.000000 on both channels against -0.000016 elsewhere: MIC source applies processing (DC removal at least). UNPROCESSED and VOICE_RECOGNITION show none.

## Assumptions (CLAUDE.md)

| # | Assumption | Answer |
|---|---|---|
| 1 | HAL delivers >16-bit | **No.** Always PCM_16 via `primary input`, whatever the encoding or layout (E/I cases). `hifi_input` is never opened |
| 2 | >48 kHz reaches the app unresampled | **No.** 96/192 kHz requests run the HAL at 48 kHz |
| 3 | UNPROCESSED supported and honoured | Not advertised (`PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` false), but accepted and routed to USB; no processing visible (DC preserved) |
| 4 | Stock recorder applies AGC/NS | Processing yes (MIC source, DC removed, mono downmix, AAC); AGC specifically not assessable without a steady tone |
| 5 | Phone powers the Scarlett over a long capture | Yes for 10 min, phantom off (P1): no drops, no device loss |

Also confirmed: routing to the Scarlett on every case (`routedToRequested=true`); `device_format` from `AudioRecordingConfiguration` agrees with dumpsys on every case; debug autostart and the time limit work; headers valid.

## Encoding and layout cases (UNPROCESSED, 10 s)

| Case | Request (client in audio policy) | Opened input (APM "Inputs") | HAL | Grid | Dropped |
|---|---|---|---|---|---|
| E1 | 48k PCM_32, stereo | PCM_16 48k mask 0xc | PCM_16 48k | 16-bit | 0 |
| E2 | 48k PCM_24_PACKED, stereo | PCM_16 48k | PCM_16 48k | 16-bit | 0 |
| E3 | 96k PCM_32, stereo | PCM_16 48k | PCM_16 48k | 24-bit* | 0 |
| E4 | 192k PCM_32, stereo | PCM_16 48k | PCM_16 48k | 24-bit* | 0 |
| I1 | 48k PCM_32, index 0x80000003 | PCM_16 48k mask 0xc | PCM_16 48k | 16-bit | 0 |
| I2 | 96k PCM_32, index 0x80000003 | PCM_16 48k mask 0xc | PCM_16 48k | 24-bit* | 0 |
| I3 | 48k FLOAT, index | PCM_16 48k | PCM_16 48k | 16-bit | 0 |

\* upsampling, as above.

`hifi_input` declares exactly PCM_32 at 96 kHz with index mask 0x80000003, matching I2. Yet `curOpenCount: 0` throughout, and the opened input is always the `primary input` profile with flags `AUDIO_INPUT_FLAG_NONE`. Samsung's audio policy does not select `hifi_input` for a third-party `AudioRecord` through any public parameter we control: encoding, rate, channel mask or source. MMAP/AAudio exclusive paths go to `mmap_no_irq_in`, which is PCM_16 too. Conclusion: **through the Android audio stack, app capture on this phone and firmware is 16-bit at no more than 48 kHz.**

The integer read path works: PCM_32 and PCM_24_PACKED files are valid, levels are consistent with float, nothing was dropped. It is kept as a measurement variable.

## P1, P2, S1

| Case | Result |
|---|---|
| P1 48k UNPROCESSED, 600 s, phantom off | Pass. 28,775,040 frames (599.48 s), `droppedBlocks=0`, no `device_lost`/read error, header ok, no zero run >2 ms on ch1 over the whole file, ch1 floor -90 dBFS every minute (minute 7: -85.9, transient). File is ~0.7 s shorter than wall time in every case (A1 too): HAL start-up latency, not drift. Battery 63 to 58 %, 38.7 to 36.6 C (screen on) |
| P2 cable pulled, run 1 | File valid, stop cause `DEVICE_DETACHED`. **Bug:** One UI does not fail the read; it reroutes the record to the built-in mic (`routing_changed routedDevice="SM-S908E (type=15)"`). The last block (1920 frames, 40 ms) was built-in mic audio (L=R, -29 dBFS), after ~120 ms of digital silence from the dropped USB stream. Violates the "never record from the built-in mic" invariant |
| P2 run 2 (fixed build) | Pass. Final frames = `framesWritten` at the reroute (771,840); tail is 4 zero blocks, no foreign audio. Fix: routing listener sets `routedAway` before emitting the event; the read loop drops blocks while it is set. Residual: a block read before the main-thread callback runs would still be written |
| S1 Samsung Voice Recorder, highest quality | Through the Scarlett (after a replug; the first attempt silently recorded the built-in mic because the Scarlett was not attached and the app gave no warning). APM client: `AUDIO_SOURCE_MIC`, PCM_16 48k **mono** (mask 0x10) on `primary input`; file AAC-LC 256 kb/s mono 48 kHz. Both inputs downmixed to one channel, DC exactly 0 (processing, as A6), lossy. AGC not assessable (no steady tone). Not `hifi_input` either |

Replug note: later replugs registered normally; the null-descriptor failure seen on the first attach did not recur today.

## Gate

| Question | Answer |
|---|---|
| Does Path A beat the stock recorder? | Yes. Two separate channels (stock: mono downmix of mic + inst), lossless float WAV (stock: AAC), UNPROCESSED with DC preserved (stock: MIC source, processed), routing verified and a detach never leaks built-in mic audio |
| Can Path A deliver 24-bit or native >48 kHz? | No. HAL is PCM_16 at most 48 kHz for every app request, and the stock app gets the same port; `hifi_input` is never opened |
| Stable over 10 min, phantom off? | Yes |

**Decision: Path A is viable as a clean 16-bit/48 kHz two-channel recorder.** Path B is needed only if 24-bit or native high rates are a requirement; that is the user's product call (16-bit gives about 96 dB of range against the Scarlett's about 120 dB, so gain staging matters more). Decision-table row "A1 and S1 indistinguishable" does not apply.

## Remaining

- P3 (phantom on, optional) not run.
- Steady-tone comparison for AGC in the stock recorder not done (not needed for the gate).

## Unresolved questions

- Why were USB string descriptors null on the first attach, and does it recur after replugs or only after long uptime?
- Which client does Samsung's audio policy route to `hifi_input`, if any (stock recorder, privileged apps, a developer setting)?
