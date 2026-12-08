# Project Changelog

## 2026-12-08
### Added (usb-capture: built-in mic capture on request)
- `CaptureService.startBuiltInMicCapture(config, maxDurationMs, take)` records the phone's own mic (`audio/BuiltInMic`, `TYPE_BUILTIN_MIC`) with the same engine, files and stops as a USB take. It is a separate, explicit call: `startCapture` still never falls back to it. No device-detach watch (plugging or unplugging other devices does not stop it); a reroute to another input still stops it as `ROUTE_MISMATCH`. The capture notification title is now "Recording audio". Used by HopAmSieuChuan's phone-mic record mode; the Recorder app does not call it.

## 2026-12-04
### Added (Library: Trash)
- Library has a third section, Trash: the app's takes in the system trash (`MediaStore.createTrashRequest` keeps them 30 days as hidden `.trashed-<expiry>-<name>` files; Samsung's Gallery and My Files recycle bins do not show them). Files are grouped per take (an audio take's parts and tracks, a video take's MP4 and WAV) with kind, file count, size and days left; Restore (`createTrashRequest(false)`), Delete and Empty trash (`createDeleteRequest`) go through the system dialog, which is the confirmation (`storage/TrashBin`, `storage/TrashedTake`, `ui/TrashViewModel`, `ui/TrashList`). Plan: `plans/261204-2040-library-trash/plan.md`.
- Verified: build, 205 JVM tests (5 new for names and grouping), lint. On the S22: 90 takes, 824.8 MB listed (110 `.trashed-*` files on disk); restoring test take 261204-202515 put its MP4 and WAV back under their names and in the Video section (`trash_restore confirmed=true`); deleting it from the Library returned it to Trash; declining the delete dialog changed nothing (`trash_delete confirmed=false`). A confirmed delete for good was not run on the device.
### Changed (Record tab without hint lines or panel)
- The rings are no longer on a panel and are drawn 10% larger (`RECORD_HALO_SCALE = 1.1`: ring width, spacing, the gap to the button and the labels; the 77/55 dp button keeps its size). The Video tab stays 20% smaller than the Record tab (halo 0.88, button 0.8).
- The per-input gain hint lines ("Mic · −40.0 dB · Low: raise the gain") and the "Aim for peaks in the tinted band…" caption are gone from the Record tab, at the user's request; the panel holds only the rings around the button. The held level stays on each ring, and the hint (including Quiet) is still read out in the rings' content description. Verified on the S22; build, 200 JVM tests, lint.
### Added (level rings on the Video tab)
- The Video tab draws the Record tab's rings around its shutter at 80% size (button, ring width, spacing and labels all scaled), on a dark disc so they read over the picture. Same input choice, colours, hold, clip latch and tap-to-reset; no hint lines over the picture.
- The idle meter runs on the Video tab too. Screens register by key (`setScreenVisible("record"|"video", …)`), and a screen counts as gone only 500 ms after it leaves, so switching between Record and Video keeps the input open instead of closing and reopening it.
- A video take releases the idle meter's input before its capture starts (`RecorderViewModel.releaseInput`), the same one-record-at-a-time rule as an audio take; a refused start leaves the meter running.
- Verified: build, 200 JVM tests, lint. On the S22: rings move on the Video tab before a take; take `261204-202515` logged `monitor_stopped` before `video_take_start`, routed to the Scarlett, 0 dropped blocks, rings kept moving during the take, `monitor_started` again after `capture_stopped`, MP4 muxed with sound. Record → Video → Record → Video gave one `monitor_started`; leaving for Library stopped it.
### Changed (ring and button sizes, gradient segments)
- Record button: a 77 dp disc that turns into a 55 dp stop square (was 80/60). Rings are 24 dp wide (was 30); spacing stays 15 dp. Sizes set by the user.
- Lit segments follow the record button's gradient along the arc (`MoltenStops`: gold at -60 dBFS, ember at -30, red at 0) instead of gold to -6, ember to -2 and red above. Red now starts well below the clip point, so a clip is shown by the red outline and "CLIP" label only. The unlit target band stays gold at 50%.
- Verified: build, 200 JVM tests, lint; on the S22 the new sizes and the gold-to-orange Mic ring at about -38 dBFS.
### Changed (UI/UX review fixes, `plans/reports/ui-ux-review-261204-1951-app-ui-ux-review.md`)
- Gain hint: a held peak at or below -45 dBFS now reads "Quiet: play or sing to set the gain" instead of "Low: raise the gain". The idle Scarlett mic held -48 to -55 dBFS with nobody playing, which used to ask for more gain on room noise (`MeterState.QUIET_DB`).
- Each hint line now carries the held level ("Mic · −37.8 dB · Low: raise the gain"), so the number is readable without the rotated ring labels. dB text uses a real minus sign.
- The unlit target band (-12 to -6 dB) is gold at 50% instead of 22%: 3.0:1 against unlit segments, 3.6:1 against the panel (was 1.4:1).
- TalkBack: a latched clip can be reset with the "Reset clip on Inst/Mic" custom action (it was tap-only).
- While a take is being finished, "Stopping… saving the take" replaces the format line under the timer (it was only in the content description).
- The format line reads "Raw input" for the UNPROCESSED source (was "Unprocessed (requested)"); other sources keep their name, and a fallback keeps its banner.
- Settings > Files: the third choice is "All three" (was "All").
- The Record tab keeps the header at the top and centres the timer, rings and hints in the space below; it still scrolls when the content does not fit.
- The Video shutter is the Record tab's frameless button (80 dp disc, 60 dp stop square, 96 dp target) instead of a steel-ringed 62/30 dp one; `ShutterButton` is gone.
- Verified: build, 200 JVM tests, lint. On the S22: centred layout, "Raw input", dB in the hint lines, brighter band, "All three" fits, Video shutter. Not checked on the device: the Quiet hint (the mic held -36 dBFS during the check; covered by unit tests), "Stopping…" text, and the TalkBack action.
### Changed (Record tab: rings around the record button)
- The halo meters are concentric rings around the record button:
  - With Both, Input 1 (Inst) is the outer ring and Input 2 (Mic) the inner ring. With one input there is one ring.
  - Each ring has its name at its start (bottom left) and its held level at its end (bottom right), both drawn along the ring in the bottom gap. A latched clip shows "CLIP" in red there and outlines the ring in red; tapping a ring resets its clip.
  - The gain hint is one line per input under the rings.
- Meter colours follow the app's molten palette (the record button's gradient):
  - Segments are gold rising to ember towards -6 dBFS, ember up to -2, red above.
  - The tinted target band is gold.
  - The "Good level" hint is gold and "Hot" is ember.
- The record button has no frame and no text label under it; its state stays in the content description.
  - The button is an 80 dp disc that turns into a 60 dp stop square, in a 96 dp touch target.
  - The rings are sized from the button, not from the screen width. They are 30 dp wide and 15 dp apart, and the innermost ring sits 15 dp outside the disc. The labels at the ring ends now run across the ring (along its radius) instead of along it. The level label drops the "dB" unit to fit (the content description keeps it). These values were set by the user on the S22.
- The timer goes back to 0:00:00 once a take has ended (it kept the last take's length).
- Verified: build, 200 JVM tests, lint. On the S22: two concentric rings around the button, names and levels along the ring ends, molten segments and gold target band, the button turns into a square while recording, and the timer reads 0:00:00 again after Stop.
### Added (meters before recording)
- The Record tab's halo meters now move before a take starts, so the Scarlett's gain can be set without a throwaway take.
- `audio/InputMonitor` opens the same `AudioRecord` a take would (`CaptureRecordFactory`, 48 kHz PCM_16, source AUTO, the USB input as preferred device) and feeds a `LevelMeter`; no file is written.
- Blocks that arrive after the platform routes away from the USB device are not metered.
- `ui/LiveMeter` ticks its levels into `MeterState` every 100 ms.
- The meter runs only while the Record screen (or its Settings) is shown with the app started, `RECORD_AUDIO` is granted, a USB input is attached and nothing records.
- Tapping Record releases it before the capture opens. It restarts after the take, stops on leaving the tab or backgrounding the app, and the clip latch is kept across the switch.
- While it runs, the microphone privacy indicator is on.
- Verified on the S22: idle Mic meter read -54.5 dBFS room noise ("Low: raise the gain"). Logs show `monitor_started`, then `monitor_stopped` before `recorder_start`, `monitor_started` again after `capture_stopped`, and stop/start on leaving and returning to the tab and on Home. The take recorded normally (0 dropped blocks). Build, 200 JVM tests, lint.
### Added (Normalize: raise quiet takes after Stop)
- Settings > Loudness: Raw (default) or Normalize. With Normalize, after a take stops its files are rewritten with one gain that brings the loudest sample to -1 dBFS, so nothing clips. The gain is shared across a track's parts and channels, so the Inst/Mic balance in a stereo file is kept; split files (inst, mic) get one gain each. It is capped at +30 dB and skipped when the peak is below -50 dBFS (room noise only: the XLR mic in a quiet room peaked at -54.6 dBFS) or the boost would be under 0.5 dB (`audio/PeakNormalizer`). The original is replaced the same way as the mono conversion (pending copy, delete, publish).
- Record tab: mono and normalisation happen in the same single rewrite per file (`storage/AudioTakeShaper`); the toast names the gain ("Normalized +22.7 dB"). Video tab: the MP4's AAC and the take's WAV get the same gain (`PcmSource(gain)`, `TakeWavRewriter.align(gain)`), and the toast says "normalized +N dB". Measured motivation: the voice take 261204-131556 peaked at -23.7 dBFS.
- It is digital gain on 16-bit samples: it raises the noise floor by the same amount and rounds to 16 bits without dither. The Scarlett's gain knob (or its Auto Gain) remains the better fix; the setting's caption says so.
- `ChannelLevels` now tracks per-channel sample peaks; `TakeWavRewriter.liveChannel`/`keepChannel` became `scan` (returns the levels, logs `take_levels` with RMS and peak) and `rewriteTrack`; `VideoStore.takeWavs` takes a track.
- Library: the three takes already on the phone were normalised once from the PC with the same rules (originals kept in `captures/library-before/`): `261204-131534` mono +21.6 dB, `whale` mono +11.2 dB, the video take `261204-120825` WAV mono +30 dB (its MP4 left as recorded). They were pushed over the originals with adb, rescanned, and their MediaStore owner set back to the app (a shell push makes `com.android.shell` the owner, which hides the file from an app without storage permission; `261204-131534` had no owner since the earlier adb restore).
- Library cards label a take's main file "Mono" when it has one channel (it said "Stereo" after the empty-input conversion).
- Verified: build, 200 JVM tests, lint. On the S22: with Normalize on, a 6 s take logged `take_levels` and `wav_rewritten channel=2 gainDb="30.0"`. Its room noise peaked at -54.6 dBFS, above the first -60 dBFS threshold, so the threshold was raised to -50. A rerun peaked at -59.7 and was made mono without gain. Library shows the rewritten takes. Voice takes with Normalize on: audio `261204-183719` (peak -33.7 dBFS on Input 2) became mono +30 dB (the cap), peak -3.66 dBFS, RMS -18.1, 16-bit grid, header consistent; video `261204-183736` (peak -34.3) got mono AAC 48 kHz at -4.3 dB max / -19.5 dB mean (ffmpeg volumedetect) and its WAV mono +30 dB, peak -4.31, cut 143721 frames (3.0 s) to the MP4's start. The XLR mic's gain on the Scarlett is low enough that voice hits the +30 dB cap.
### Added (Settings screen, input choice, gain-halo meters)
- A gear icon on the Record tab opens Settings (system back or the arrow closes it; locked while a take runs). It holds "Record from" (Inst, Mic, Both), the file layout when Both is chosen (Stereo, Inst + Mic, All; the last was labelled "Both" before), and "New file every". The settings left the bottom of the Record tab.
- Inst or Mic: the take is one mono WAV of that input (`<take>-inst.wav` / `<take>-mic.wav`, new `OutputMode.INST` / `MIC`; the capture itself stays stereo so the framework never downmixes). A video take keeps that input alone in the MP4's AAC track and its WAV (`TakeFinisher.finish(channel)`), instead of scanning for an empty input. Both behaves as before, including the empty-input mono rule.
- The bar meters are replaced by rings of LED segments like the Scarlett Solo 4th Gen gain halos (`ui/GainHaloMeter`): green, amber above -6 dBFS, red above -2, peak hold, tinted -12..-6 target band, a red outer ring while a clip is latched (tap to reset). Only the chosen input's ring is shown; Both shows two. `LevelMeterBar` is removed.
- Verified: build, 186 JVM tests, lint. On the S22 (2026-12-04): Settings opens from the gear and saves Input/Files/New file every; Both shows two rings, Mic one larger ring; a Mic take logged `output=MIC` and wrote `261204-181559-mic.wav`, mono PCM16 48 kHz, 16-bit grid, header consistent, RMS -82 dBFS (the mic, not an empty input). Not yet checked: a ring lit by real signal and a clip, and a video take with Inst or Mic.
### Changed (one empty input: mono instead of one-sided stereo)
- A stereo take whose other Scarlett input was empty (nothing plugged in) is now saved as mono from the live input, so it plays in both ears instead of one. Before, a mic on Input 2 played only in the right ear. A channel counts as empty when its whole-take RMS is below -84 dBFS and the other channel is at least 6 dB louder (`audio/ChannelLevels`; measured on 32 Scarlett captures: an unplugged input reads about -90 dBFS, a mic in a quiet room -78 dBFS or more). Two live or two empty inputs stay stereo.
- Record tab: after a stereo-only take ends with its files final, every part is rewritten as mono and a toast names the input that was empty. Split and Both takes are left as they are (they already have one file per input). Renaming waits for the conversion.
- Video tab: the MP4's AAC track is mono from the live input (`PcmSource(onlyChannel)`), and the take's WAV is rewritten mono in the same pass that cuts it to the video's start. The toast says "mono, Input N only".
- `TakeWavAligner` is now `TakeWavRewriter` (alignment and mono in one pass). It no longer renames the original: the copy is written as a hidden pending entry (`<take>-rewrite[-partNN].wav`), the original is deleted, then the copy takes its name and is published. On the S22 a rename right after a capture raced the media scanner, which put the old name back in MediaStore while the file on disk had the new one (the take was then unreadable from the app until renamed back over adb). Stream helpers moved to `storage/WavStreams`.
- Verified: build, 184 JVM tests, lint. Not yet checked on the device.


### Changed (screen and playback output)
- The screen stays on while the app is on screen (`FLAG_KEEP_SCREEN_ON`): a screen timeout stopped the activity and with it a running video take. Pressing the power button or leaving the app still ends a take (the camera cannot film in the background).
- Playback can go to Bluetooth: the output choice is now Speaker / Bluetooth / USB interface. Bluetooth pins playback to the connected A2DP or LE Audio device; with none connected it plays on the speaker, never on the system default, because with the Scarlett attached that would be the Scarlett.
- Verified: build, 170 JVM tests, lint. On the S22: the app window carries `FLAG_KEEP_SCREEN_ON` (`fl=81810180`); with a Bluetooth A2DP device connected, a recording played with "Bluetooth" selected goes to `AUDIO_DEVICE_OUT_BLUETOOTH_A2DP` (`dumpsys media.audio_flinger`). The fallback to the speaker with no Bluetooth device and a full screen-timeout wait on the Video tab were not run.

### Changed (Milestone 3, phase 15: video takes in sync with the sound)
- Video takes start with a 3-2-1 countdown (toggle "3s/Off" beside the shutter, saved). The USB capture starts at once and the countdown runs once its audio actually flows; the video file starts at "0". Stop during the countdown cancels the take and keeps no files. The timer counts from the first video frame.
- The camera video is no longer recorded by CameraX's `Recorder` but by the app's own H.264 encoder behind a CameraX `VideoOutput` (1080p30, 17 Mbps, 1 s keyframes, like before). Every frame keeps its sensor time, so the first frame's capture time is exact; the encoder runs while the Video tab is open so a take starts without encoder start-up.
- The sound is placed by the two clocks (`AudioRecord.getTimestamp` and the frame times, both BOOTTIME) instead of assuming both start together. Before this, every MP4's sound played about 0.3 s early (the USB capture delivers its first frame ~0.55 s after it starts). The take's WAV is cut (or padded) to start with the MP4, through a copy that replaces the original only once complete. A take whose clocks are missing is saved as before and the toast says "not synced".
- Review fixes before the device runs: an encoder that died (or a recording begun as it died) no longer blocks every later take; a file that cannot be opened ends only that recording; a codec or muxer that fails to set up is released; the 2 s audio-clock deadline counts frames read, not frames written; the toast says when the WAV was kept uncut.
- Verified: build, 170 JVM tests (`TakeTimeline`, countdown and cancel in `VideoTake`), lint. On the S22, take `261204-101734` (countdown on): `av_clock` lead 3040.96 ms (sound began 3.04 s before the first video frame), MP4 H.264 High 1080p 17 Mbps rotation 90 with AAC starting at 0 and ending 70 ms after the video, WAV cut to 17.40 s (16-bit grid, header consistent, the `-uncut` original deleted). Countdown off (`261204-102219`): the first video frame came 1.69 ms before the first audio frame, so 81 frames of silence lead the sound and the WAV. Cancel during the countdown (`261204-102325`): no MP4, WAV or camera file left. The clap measurement of the remaining offset (±20 ms target) is still to do.

### Added (Library: video takes)
- The Library has an "Audio | Video" switch. The Video section lists video takes newest first: a thumbnail that opens the MP4 in the phone's video player, the title, date, duration and size, and the take's WAV with play/pause and seek (same output choice as the Audio section). A take missing its MP4 or its WAV is still listed with a note. Switching sections stops playback.
- Delete on a video take moves its MP4 and every WAV part to the trash in one system request (the same 30-day MediaStore trash as the Audio section; the system dialog is the confirmation). It is off while a capture runs or while the sound is being added, so a mux never loses its WAV, and it stops the WAV if it is playing. No share for video takes. On the S22 only the cancel path was checked: Delete opens the system trash dialog listing the take's files, and Deny returns to the app with nothing moved. A confirmed delete of MP4 + WAV was not tested (no Scarlett attached to film a throwaway take).
- The play/seek row is shared by the Audio and Video cards (`PlaybackRow`). Share and the debug autostart parsing moved out of `MainActivity` (`ShareIntents.kt`, `DebugAutostartIntent.kt`), which is back under 200 lines.
- Verified: build, 162 JVM tests (3 new for pairing MP4s and WAVs), lint. Checked on the S22: 10 takes listed with thumbnails; the WAV plays, seeks and replays from the end; switching to Audio stops it; the thumbnail opens the MP4 in the phone's player and stops the WAV.

### Changed (Video tab layout)
- The Video tab is now a full-screen preview with camera-app controls over the picture: the USB interface name (green dot when ready) top left, the elapsed time with a blinking red dot while recording top right, a round shutter button bottom centre in the Record button's style (steel ring, gold-to-red disc that shrinks to a square while recording, greyed while it cannot be used), raised 10dp above the bottom edge and a flip-camera button beside it (hidden during a take). The level meters (Input 1, Input 2, clip lamps) are gone from this tab; they stay on the Record tab.
- One status line over the picture replaces the text under the preview: camera errors, "Starting…", "Saving…", "Adding the sound… NN%", a missing USB interface or microphone permission, and why the last take stopped.
- Checked on the S22: without the Scarlett, the dimmed shutter and the missing-interface line; with it, ready / recording (timer, stop square, flip button hidden) / "Adding the sound… 71%" / done; take `261204-062139` muxed in 1.4 s.

## 2026-12-03

### Added (Milestone 3, phase 14: sound in the MP4)
- A video take's MP4 now has the Scarlett sound: after Stop the take's WAV is encoded to AAC-LC (48 kHz stereo, 256 kb/s) and muxed with the camera's video into `Movies/UsbCapture/<take>.mp4`; the Video tab shows "Adding the sound… NN%". The WAV stays in `Recordings/UsbCapture/Video` for editing.
- The camera now records into app-private storage; the final MP4 is created pending and published only when complete, so the gallery never shows a silent or half-written file. If the sound cannot be added the video is published without it and the toast says why; if that also fails the camera file is kept for a retry (phase 16).
- Video takes always record one stereo WAV without timed parts, whatever the Record tab's output settings.
- Sync offset is 0 for now: phase 15 measures it.
- Verified: build, 159 JVM tests, lint; on the S22 a 32 s take muxed in 3.7 s, `ffprobe` shows H.264 1080p + AAC-LC stereo 48 kHz, AAC levels match the WAV per channel, the camera file is deleted and the WAV is unchanged.

### Added (Milestone 3, phase 13: video takes)
- The Video tab records: one button starts the USB audio capture first and the camera (video only, no CameraX audio) once the audio records from the Scarlett; Stop ends both. A capture that is refused, fails or is routed away never starts the camera.
- Any side that ends stops the other: Stop on either tab, the notification, USB unplug, routing change, a camera error, closing the Video tab or leaving the app. The take keeps the first reason and the toast says what was saved.
- Files: the MP4 goes to `Movies/UsbCapture/<take>.mp4` (silent in phase 13; phase 14 adds the sound); the WAV goes to `Recordings/UsbCapture/Video/`, so the Audio library never lists it. `CaptureService.startCapture` takes a `TakeName` (session name and folder), carried in `CaptureStatus.take`.
- Rotation is held during a take (a rotation would recreate the activity and close the camera); the lens switch is hidden during a take. The lens choice now survives leaving the tab (`VideoViewModel`).
- Verified: build, 148 JVM tests (10 new for the `VideoTake` state machine), lint. On the S22: a 1-minute take gives a portrait H.264 1920x1080 MP4 (video only, 69.70 s) and a 16-bit WAV (69.12 s, 0 dropped blocks); closing the tab, Home and the notification Stop end both and keep both files; the Audio library lists none of the video WAVs. Found on the device and fixed: Stop from the notification was reported as a failure ("the audio capture ended"). Unplugging the Scarlett mid-take stops both and keeps both files (WAV clean, no built-in mic tail); its reason had reused the Record tab sentence naming the audio folder, now only the reason is shown.

### Added (Milestone 3, phase 12: Video tab)
- New Video tab between Record and Library, kept apart from audio recording. It shows the camera preview (back camera, switch to front), the USB input header and the Mic/Inst meters (they move only while a take records; video recording arrives in phase 13).
- CameraX 1.3.4 (camera2, lifecycle, video, view); builds against SDK 34. The preview is bound together with a video-only 1080p `VideoCapture` so the stream combination is proven now; CameraX audio is never enabled.
- `CAMERA` permission, asked only from the Video tab (audio-only users are never asked at launch), with the same "denied permanently, open settings" handling as the microphone. Camera errors (in use by another app, disabled, stream config) are shown on the preview and logged as `camera_error` / `camera_failed`. The camera is open only while the Video tab is shown and the app is in the foreground.
- The preview uses a TextureView (`PreviewView` COMPATIBLE mode): the default SurfaceView sits under the window and the tab's background hid it (black preview on the S22). The preview asks for 16:9 like the video, so it frames what will be recorded (it was 4:3).
- Verified: build, 138 JVM tests, lint; on the S22 both lenses, preview + video streams 1920x1080 together, the camera closes off the tab and on Home, permanent denial opens settings, and a Record-tab take afterwards is clean (16-bit grid, 0 dropped blocks).

### Changed (app icon)
- Launcher icon is now the pixel-art winged knight supplied by the user. Adaptive icon: the art is the foreground (`mipmap-*/ic_launcher_foreground.png`, 80 dp in the 108 dp layer, so the launcher mask also trims the art's rounded black corners) on a sky-navy background; the themed (monochrome) layer is derived from the art's brightness. Replaces the ember microphone vectors. Checked on the S22 home screen.

### Fixed (codebase review, `plans/reports/code-reviewer-261203-1430-*.md`)
- Rename (Library and after Stop) is all or nothing. It refuses a name another take already uses (ignoring case), names ending in `-mic`, `-inst` or `-partNN` (they were read back as a track or part and merged takes), empty names and names starting with a dot; the dialog explains why. Every new file name is read back, because MediaStore may store `name (1).wav`; any failure renames the files already done back to the old name.
- A stop the capture thread does not confirm within 3 s no longer leaves the app stuck in "stopping": the watchdog stops the `AudioRecord` so a blocked read returns, a second Stop tap does the same, and the Record tab says the stop is taking too long.
- A take the system silences part way (a call, another app taking the input) is no longer reported as clean: `client_silenced` is logged, the Record tab says from when the take is silence, and no name dialog is offered. On the S22 Samsung Voice Recorder refuses to start ("cannot start a new recording") while this app records, so it never silences a take; the silencing path is covered by unit tests only (a phone call is the remaining device case).
- A route that is another device from the first block on is now dropped like a later reroute. The banner no longer claims that nothing from the other input reached the file.
- After a write error all files of a split take end on the same block, and a part whose switch failed is deleted instead of left as an empty file.
- The Record tab shows the source actually used and says when the phone refused Unprocessed, instead of a fixed "Unprocessed".
- Permissions: dismissing the system dialog by tapping outside no longer counts as "don't ask again"; a real block is remembered across rotation and restarts.
- Rotating the phone while a name dialog was open crashed the app (`FocusRequester` used before the dialog's field was attached). Focus is now requested once the field exists; verified on the S22 in both directions with the typed text kept.
- The name dialog after Stop appears on any tab, and only when this Stop tap actually stopped the take. Typed names and an open rename dialog survive rotation. A failed first listing offers Try again; the trash count survives process death.
- Library: a playback tick recomposes only the playing card; the card is one checkbox in selection mode and offers a "Select" accessibility action otherwise; seek slider and clip lamp have accessibility labels; play buttons are 48 dp; segmented labels end in an ellipsis at large font sizes.
- `scripts/analyze-wav.py`: integer PCM clipping counts the positive rail; an all-zero window reports `grid=n/a (silent)` instead of `16-bit`; a chunk after `data` (LIST, id3) is no longer analysed as audio (`trailing_bytes`); a truncated `fmt ` chunk is an error, not a traceback. New tests: `python -m unittest discover -s scripts`.
- Docs: system-architecture statements on encoding, source selection and rotation; broken table rows.
- 138 JVM tests (+24: name rules, Library selection and recording guard, take end, source order, writer failure paths).

### Added
- Library: long-press a recording to enter selection mode; tap more cards (or "All") and delete them together through one system trash dialog. The bar with the count, total size, All and Delete stays on top while scrolling; Back or the close button leaves selection mode. The take being recorded cannot be selected.
- Stopping a recording on the Record tab opens a "Name this recording" dialog, prefilled (and selected) with the default name; Save renames every file of the take, Keep leaves the default. Only complete takes are offered; a take that stopped on a problem keeps its banner instead.
- Library: "Play through" choice between the phone speaker (default) and the USB interface, with a warning that playing through the interface can disconnect it on this phone. Applies immediately, even while playing, and is remembered.

### Changed (names and notices)
- Default take name is now `yyMMdd-HHmmss` (for example `261203-140438.wav`, with `-partNN` / `-inst` / `-mic` as before) instead of `usbcapture-yyyyMMdd-HHmmss-48000hz`. Older takes keep their names and still list.
- One-off notices (saved, renamed, moved to trash, playback errors, listing errors) are toasts now instead of banners that took space on screen. Conditions that stay true (route warning, no interface, lost audio blocks, a take that stopped on a problem) remain banners.

### Fixed
- Library sometimes showed "Could not list recordings": a newer reload cancelled the running one and the cancellation was reported as a failure. Cancellation is no longer treated as an error.
- The Scarlett disconnected (LED on, gone from Android) a few seconds after audio played out through it. Root cause is in the phone's USB audio path: after a playback stream to the Scarlett stops, the next USB stream start fails (`AGM Error:-131`), and the kernel's USB autosuspend then drops the device. A first fix that held a USB connection open kept the device on the bus but left the path stuck, so later recordings got only ~28% of real-time frames (the timer ran slowly, files came out short); it was removed. Playback now defaults to the phone speaker, and choosing the interface shows a warning. Verified on the S22: capture, stop, capture again delivers full frames.
- Input labels and split files were swapped for the Scarlett Solo 4th Gen: USB channel 1 is Input 1 (instrument/line jack) and channel 2 is Input 2 (XLR mic). Meters now read "Input 1 · Inst" / "Input 2 · Mic", channel 1 goes to `-inst.wav` and channel 2 to `-mic.wav`. Split files recorded before this fix have the two suffixes the wrong way round.

### Changed (ember palette and app icon)
- App name is now "Magicz Recorder" (launcher label only; the package id and the `Recordings/UsbCapture` folder are unchanged so existing recordings stay in the Library).
- New adaptive launcher icon (`mipmap-anydpi/ic_launcher`): a gold-to-lava microphone with ember sound waves on smoky slate, plus a monochrome layer for themed icons. Replaces the green vector icon.
- App palette moved to ember tones: slate surfaces, orange primary, gold secondary, steel tertiary; the record button uses the same gold-to-lava gradient as the icon. Meter colours keep the audio convention (green good, amber hot, red clip).

### Changed (UI redesign)
- Dark studio theme for the whole app (`AppTheme`): dark surfaces, red record accent, tabular figures for timers and dB readouts, a matching dark window background (no light flash on launch) and edge-to-edge system bars.
- Recorder: an input header with a READY/REC/OFFLINE lamp, a large timer, LED-segment meters with a dB scale and a CLIP lamp, a round transport button (dot to stop square), and segmented controls for the file settings with a one-line explanation of each choice.
- Library (was Recordings): icon play/pause buttons, the playing position next to the track, and Rename/Share/Delete as icons. Navigation tabs have icons. Diagnostics uses the same theme.
- Icons are eight vectors in `AppIcons` instead of the material-icons-extended dependency.

### Added (Phase 10)
- Recordings tab: the app's recordings grouped by session (split files and parts together), duration and format from the WAV header, an "incomplete" flag when the header does not match the data, play/pause/seek, rename of a whole session, share with a per-URI read grant, and trash through the system request (MediaStore keeps trashed items 30 days). Playback stops when a capture starts. 114 JVM unit tests.

### Added (Phase 09)
- Recorder screen as the start screen: one-tap Record/Stop, elapsed time, Mic and Inst meters (-60..0 dBFS, -12..-6 target band, 2 s peak hold, clip latch cleared by tap, gain hint), plain-language messages, saved output mode and part length. Diagnostics moves to a second tab. 103 JVM unit tests.

### Changed
- Source AUTO tries UNPROCESSED first and falls back to VOICE_RECOGNITION only if the record cannot be built. It used to trust `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`, which the S22 Ultra reports false although UNPROCESSED works unprocessed.

### Added (Phase 08)
- File rotation: `--ei partMinutes` starts a new set of files (`-part01`, `-part02`, ...) every N minutes, and a capture without it continues in a new part instead of stopping at the WAV size limit. Parts switch between two blocks on the writer thread, so they are contiguous; a failed open stops the capture and leaves the previous part final. Verified on the S22 Ultra with 1-minute parts in `both` mode. 87 JVM unit tests.

### Added (Phase 07)
- Output modes `stereo` (default), `split` (`<session>-mic.wav` from ch1, `<session>-inst.wav` from ch2) and `both`, chosen with `--es output`. `WavWriter` writes every block to each `WavOutput` through `WavTrack`, so all files of a session hold the same frames; a size limit stops them all at the same frame and failures name the file. Verified on the S22 Ultra: mono files are byte-identical to the stereo channels, and unplugging stops both split files at the same frame. 81 JVM unit tests.

### Verified (Phase 06)
- On the S22 Ultra: A1 and a 2 min P1 write 16-bit WAV (`grid=16-bit`, `header_ok=yes`), HAL PCM_16 48 kHz on USB, 0 dropped blocks, no gaps, 11.52 MB/min. P2: unplugging stops the capture on `ROUTE_MISMATCH` with no frames written after the reroute.

## 2026-12-02

### Changed (Phase 06)
- Default capture is now `ENCODING_PCM_16BIT`, written as 16-bit PCM WAV: bit-exact to the HAL and half the size of float32. Float, PCM_32 and PCM_24_PACKED remain diagnostics encodings written as float32.
- `WavFloatWriter` became `WavWriter` (`SampleFormat` PCM_16 or FLOAT_32) with a pool of reusable block buffers; the per-block `copyOf` on the capture thread is gone. Header building moved to `WavHeader`. 74 JVM unit tests.

### Added
- Measurement variables: capture encoding (`float`, `pcm_32`, `pcm_24_packed`) and channel layout (`stereo`, `index`) as autostart extras, logged in `capture_started`. Integer PCM is converted to float32 per block in preallocated buffers. 68 JVM unit tests.

### Fixed
- Unplugging the interface leaked one block (40 ms) of built-in mic audio into the file. One UI reroutes the record instead of failing the read. The engine now drops every block read after the route moves to another known device (severity: invariant violation; impact: last 40 ms of a detached capture).

### Decisions
- Path A chosen for Milestone 2 (16-bit/48 kHz). Path B deferred.

### Measured (Phase 05)
- P1 (10 min, phantom off): no dropped blocks, no device loss. P2 (cable pulled): the file stays valid and stops on `DEVICE_DETACHED`. S1: Samsung Voice Recorder records USB input as mono AAC from the MIC source. Gate: Path A is viable at 16-bit/48 kHz.
- S22 Ultra (Android 16, One UI 8) with the Scarlett Solo 4th Gen: app capture always runs the HAL at PCM_16, at most 48 kHz, through `primary input`. 96/192 kHz requests are upsampled from 48 kHz. Neither integer encodings nor an index channel mask select the PCM_32 `hifi_input` port. Routing, `device_format` vs dumpsys, autostart, time limit and WAV headers were verified on the device; no dropped blocks.
- First attach failed: null USB string descriptors made audio policy reject the device (`APM failed ... error=1`). A reboot fixed it.
- Diagnostics UI (Phase 04): one Compose screen with USB input, rate and source pickers, start/stop, requested vs device-side format, routing, levels, last-stop details and an explicit final/not-final file state. Debug-only adb autostart (`--ez autostart true --ei rate --es source --ei seconds`) with a 10 s wait for its conditions; the service enforces the time limit. Permission flow handles permanent denial. 62 JVM unit tests in total. Not yet run on a device.
- Capture service (Phase 03): `CaptureService` (microphone foreground service), process-scoped `CaptureState`, `CaptureStatus` reducer with separate stop cause, error, warning and stop-timeout, ongoing notification with Stop, structured logcat lines via `CaptureLog`. 36 JVM unit tests in total. Not yet run on a device.
- Capture core (Phase 02): `UsbCaptureEngine`, `WavFloatWriter` (bounded queue, periodic header rewrite, 4 GB guard), `LevelMeter`, `UsbInputDevices`, `CaptureRecordFactory`, `RecordingStore`, with 20 JVM unit tests. Independently reviewed; fixes include per-session stop handling, a device-side format event, and a clip threshold that catches the positive rail. Test results and lint findings now print to the console.
- Gradle project scaffold (Phase 01): single `app` module, Kotlin 2.0.20, Compose, AGP 8.5.2 on Gradle 8.7, `compileSdk` 34, `minSdk` 31, manifest with microphone foreground-service permissions and no `INTERNET`, placeholder `MainActivity`.
- Agent harness: `CLAUDE.md`, `docs/` (architecture, code standards, device test protocol, roadmap), implementation plan for the Path A measurement harness.
- `scripts/analyze-wav.py`: offline WAV analyzer (effective bit-depth grid, per-channel peak/RMS/DC, clipping, digital silence, header consistency).

### Decisions
- Autostart is debug-only and ignored on reopen from Recents; in a debug build any app can trigger a capture of up to 600 s.
- A capture stops when audio is routed to another known device or the requested USB input is detached; an unknown route only raises a warning.
- 48V phantom power is off by default for all development and measurement; phantom-on is an optional case (P3).
- Path A (Android audio stack via `AudioRecord`) first; Path B (libusb UAC2 driver) deferred behind the Phase 05 measurement gate.
- First deliverable is a measurement harness, not a full recorder.
