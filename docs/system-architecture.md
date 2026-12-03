# System Architecture

## Signal path (Path A)

```
Scarlett Solo (UAC2) --USB--> kernel snd-usb-audio --> Samsung USB audio HAL
   --> AudioFlinger record thread (may resample / convert format)
   --> AudioRecord (ENCODING_PCM_16 by default; float, PCM_32, PCM_24_PACKED for diagnostics; preferred device = USB)
   --> capture thread --> bounded queue --> writer thread --> WAV PCM 16-bit, or float32 for diagnostics encodings (MediaStore)
                     \--> LevelMeter (peak per channel) --> UI state
```

Everything left of `AudioRecord` is outside the app's control. Path A can choose the source, the requested format and the file encoding; it cannot stop the HAL or AudioFlinger from resampling or reducing bit depth. That limit is what Phase 05 measures.

## Components

| Component | Responsibility | Threading |
|---|---|---|
| `audio/UsbInputDevices` | Enumerate USB inputs (`TYPE_USB_DEVICE`, `TYPE_USB_HEADSET`), expose supported rates/channels/encodings, register `AudioDeviceCallback` for attach/detach | Main |
| `audio/CaptureRecordFactory` | Build the 2-channel `AudioRecord` in the configured encoding (PCM_16 by default; float, PCM_32, PCM_24_PACKED for diagnostics) and layout (stereo or index mask), resolve the source, size the buffer, pin the device; source AUTO tries UNPROCESSED, then VOICE_RECOGNITION (`candidateSources`) | Caller's thread |
| `audio/PcmBlockReader` | Read one block and expose it as float; integer encodings are converted in preallocated buffers (`PcmConversion`, pure) | Capture thread |
| `audio/UsbCaptureEngine` | One capture session at a time: routing listener, `SilenceWatch`, read loop, device-format query, emit `CaptureEvent`s; `abort()` stops the record from outside to free a read that never returns | Own thread, `THREAD_PRIORITY_URGENT_AUDIO` |
| `audio/SilenceWatch` | `AudioRecordingCallback` on the record: reports each change of `isClientSilenced` (a call or another app took the input) as `CaptureEvent.Silenced` | Main |
| `audio/WavWriter` | Pooled block buffers (at most `queueCapacity`, no per-block allocation once warm) written to every `WavOutput` of the session; 16-bit PCM or float32 (`SampleFormat`); periodic header rewrite; counts dropped blocks. A size limit is checked on all files before any is written, so they stay the same length; failures name the file | Own thread |
| `audio/WavParts` | The current part's `WavTrack`s and the switch to the next part between two blocks (`Rotation`: every `partFrames`, or when a file would pass the size limit). The next part is opened and its headers written before the current one is finalised, so a failed open leaves it final and stops the capture; a part that never became current is discarded (`Rotation.discardPart`) and only a current one is announced (`onPartReady`). A track that fails mid-block takes the block back from the others, so all files end on the same frame | Writer thread |
| `audio/WavTrack` | One output file: the whole interleaved stream or one channel de-interleaved to mono (`WavOutput.sourceChannel`); header, data position, finalisation | Writer thread |
| `audio/WavHeader` | 44-byte RIFF/WAVE header for PCM_16 (tag 1) and FLOAT_32 (tag 3) | n/a |
| `audio/LevelMeter` | Peak per channel per block, clip counter | Called on capture thread, lock-free publish |
| `audio/CaptureEvent` | Sealed type for started / device format / routing changed / silenced / device lost / read error / write error / stopped | n/a |
| `audio/CaptureLog` | Formats events as `event key=value` lines and writes them to logcat | Main |
| `service/CaptureService` | Foreground service (`microphone`), owns engine lifecycle, notification, stop action, device-detach and wrong-route stops | Main + engine threads |
| `service/CaptureState` | Process-scoped `StateFlow`s for status and metrics; outlives the service instance | Main |
| `service/CaptureStatus` | Status model and pure reducer over `CaptureEvent`; decides when a route change must stop the capture | n/a |
| `storage/RecordingStore` | Create one part's MediaStore entries under `Recordings/UsbCapture` (`<session>[-partNN][-mic\|-inst].wav` per `OutputMode`), all or none; return read-write `FileChannel`s | IO |
| `service/CaptureSessionFiles` | `openSession`: create part 1 and the `WavWriter` whose `Rotation` creates later parts on the writer thread and reports them to the service once current; deletes a part whose switch failed | Caller's thread, then writer thread |
| `ui/CaptureConnection` | Service binding and attached USB inputs, shared by both ViewModels | Main |
| `ui/RecorderViewModel`, `ui/RecorderScreen` | One-tap recording from the first USB input with saved `RecorderSettings` (output mode, part length; 48 kHz, 16-bit, source AUTO); elapsed time in whole seconds from frames written; format line from the source actually used; plain-language messages (`RecorderUiState`: stop reasons, stuck stop, silencing, source fallback); `TakeEnd` decides name dialog, toast or banners when a take ends (pure) | Main (Compose) |
| `ui/MeterState`, `ui/LevelMeterBar` | Meter display state from `CaptureMetrics` (fall rate, 2 s peak hold, clip latch, gain hint against the -12..-6 dBFS band; pure) and its LED-segment Canvas meter and dB scale | Main (Compose) |
| `ui/AppNavigation` | Bottom navigation with icons: Record, Video, Library, Diagnostics | Main (Compose) |
| `ui/VideoLibraryViewModel`, `ui/VideoLibraryList`, `ui/VideoTakeCard`, `ui/PlaybackRow`, `storage/VideoLibrary` | Library Video section: `VideoLibrary` joins MP4s (`Movies/UsbCapture`) with WAV takes (`Recordings/UsbCapture/Video`) by title; cards open the MP4 in the system player and play the WAV through their own `PlaybackController`. `PlaybackRow` is the play/seek row shared with the Audio cards | Main (load on IO) |
| `ui/VideoScreen`, `ui/VideoOverlays`, `ui/VideoViewModel`, `video/CameraController`, `video/VideoTake`, `storage/VideoStore`, `storage/TakeName`, `CameraPermissionRequester` | Video tab (Milestone 3): full-screen preview with overlay controls (USB and timer pills, shutter, flip camera, one status line); no level meters. `VideoTake` is a pure state machine pairing the USB capture and a video-only CameraX recording (audio first, video once audio records from USB, either side ending stops the other); `VideoViewModel` runs its effects and maps `CaptureState` and `VideoRecordEvent`s to its events. After the take `TakeFinisher` reads the WAV (`PcmSource`), encodes AAC (`AacEncoder`) and muxes it with the camera's private file by timestamp (`VideoMuxer`) into a pending MP4 in `Movies/UsbCapture`, published when complete; the take's WAV stays in `Recordings/UsbCapture/Video` (`TakeName`/`TakeFolder` passed to `CaptureService.startCapture`, carried in `CaptureStatus.take`). Camera permission asked from the tab only | Main |
| `ui/AppTheme`, `ui/AppIcons`, `ui/RecordButton` | Dark ember colour scheme (launcher icon: adaptive `res/mipmap-anydpi/ic_launcher` over bitmap layers in `res/mipmap-*`), typography (tabular figures) and shapes; the app's vector icons; the transport button and REC lamp. `Panel`, `SectionTitle` and `Banner` (in `CaptureStatusPanel.kt`) are the shared building blocks | Main (Compose) |
| `ui/Notices`, `ui/NameDialog` | One-shot notices from a view model shown as toasts (`NoticeToasts`, collected once in `MainActivity`); the shared name dialog used after Stop (`TakeNameDialog`, drawn above every tab by `MainActivity`) and for Library rename; it explains names `RecordingRepository.nameProblem` refuses and keeps typed text across rotation | Main (Compose) |
| `RecordPermissionRequester` | RECORD_AUDIO (and notifications) request; a real "don't ask again" (rationale due before, none after) is persisted, a dismissed dialog is not; then Grant opens app settings | Main |
| `ui/RecordingsViewModel`, `ui/RecordingsUiState`, `ui/RecordingsScreen`, `ui/RecordingCard`, `ui/RecordingsHeader`, `ui/PlaybackController`, `ui/PlaybackOutput` | Sessions list (reloads on MediaStore changes, debounced), one `MediaPlayer` (stops when a capture starts; output pinned with `setPreferredDevice` to the USB interface or the phone speaker, saved choice, switchable while playing), rename, share (read grant per URI), trash through the system request; selection mode (long-press; selected titles live in the view model and are pruned on reload) trashes several sessions with one `MediaStore.createTrashRequest` (the count survives process death in `SavedStateHandle`). A failed first listing shows Try again. Each card gets only its own playback state (`playbackFor`), so a position tick recomposes one card; in selection mode the card is a checkbox, otherwise long-press or the "Select" accessibility action starts selection | Main; loading on IO |
| `storage/RecordingRepository`, `storage/RecordingSessions` | Query the app's own items in `Recordings/UsbCapture`, probe each WAV header, group `<session>[-partNN][-mic\|-inst].wav` into sessions (pure), rename a whole session all or nothing (refuses names that clash with another take ignoring case or that end in `-mic`, `-inst`, `-partNN`; reads every stored name back because MediaStore may append " (1)"; rolls back on failure), build the trash request | IO |
| `audio/WavHeaderReader` | Chunk-walking RIFF/WAVE parser: format, rate, data offset, declared vs available data, `isComplete` (pure) | n/a |
| `ui/DiagnosticsViewModel` | Bind to the service for commands, merge `CaptureState`, device list, selections and permissions into UI state, run pending autostart | Main |
| `ui/AutostartRequest`, `ui/AutostartPolicy` | Parse debug launch extras; decide wait / start / drop for a pending request (pure) | n/a |
| `service/MetricsPublisher` | Poll meter and writer every 100 ms into `CaptureState` | Main |
| `ui/DiagnosticsScreen` | Device picker, requested rate/source, start/stop, reported vs requested format, routed device, peaks, dropped blocks | Main (Compose) |

## Key behaviours

- **Source selection:** AUTO tries `UNPROCESSED` regardless of `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` (the S22 Ultra does not advertise it but accepts it) and falls back to `VOICE_RECOGNITION` only when building the record throws. The Record tab shows the source used and a message on fallback. The harness also lets the tester force `MIC` to compare.
- **Routing check:** after `startRecording()`, compare `AudioRecord.routedDevice.id` with the requested device; every later change is reported through `OnRoutingChangedListener`, matching or not.
- **Stereo only:** the harness always requests 2 channels. A mono request on a 2-input interface would be a framework downmix of both inputs.
- **Sessions:** a new capture cannot start until the previous capture thread has exited; `join` reports that.
- **Device loss:** `ERROR_DEAD_OBJECT` ends the capture with `device_lost`; a detach callback or a route change to another known device makes the service stop it with `stop_requested cause=DEVICE_DETACHED|ROUTE_MISMATCH`. Either way the header is finalised. An unknown (null) route only sets a warning.
- **File state:** `CaptureStatus.fileIsFinal` is true only in phase `FINISHED` with no stop timeout, no `WRITE_ERROR` and no `writerFailure` on `Stopped`.
- **Stop confirmation:** a stop is confirmed by the `Stopped` event (phase `FINISHED`). If the capture thread has not exited after 3 s the status carries `stopTimedOut`, the file must not be treated as final, and the watchdog calls `engine.abort()` (logged `stop_abort`), which stops the record so a blocked read returns. A second Stop tap aborts again. A writer stuck in storage I/O is not freed by this.
- **Silencing:** while the platform silences the capture, reads return zeros. `SilenceWatch` reports it; `CaptureStatus.silencedAtFrames` keeps the first moment, the take is not a clean finish and the Record tab says from when.
- **Crash safety:** header rewritten every 2 s with a positional write. The MediaStore entry is not created with `IS_PENDING`, so a file from a killed process stays visible and pullable.
- **4 GB limit:** 16-bit stereo at 48 kHz is about 0.69 GB/hour (6.2 h to the limit); float32 doubles that. Without parts, the writer stops at the WAV limit with `WavSizeLimitException`, the engine reports `WriteError` and the capture ends with a valid file. With parts (`Rotation`), a new part also starts when a file would pass the limit.
- **Route leaving the USB input:** One UI reroutes an open `AudioRecord` to the built-in mic on unplug instead of returning `ERROR_DEAD_OBJECT`. The routing listener marks the session `routedAway` (so does `start()` when the first route is already another device); the read loop discards blocks from then on, and the service stops on the `RoutingChanged` or detach event. Blocks read between the reroute and the listener's main-thread dispatch can still reach the file, so the message says the end of the take may hold a moment of that input.
- **Writer ownership:** once `UsbCaptureEngine.start` returns, the engine owns the `WavWriter` and closes it when the read loop ends. If `start` throws, the caller closes it.

## Observability

All events go to logcat under the tag `UsbCapture` as `event key=value ...` lines, one per event, never per audio block. Events: `capture_started`, `device_format` (device-side rate, channels, encoding, effects from `AudioRecordingConfiguration`) or `device_format_unavailable`, `routing_changed` (with `matchesRequested`, `framesWritten`), `client_silenced` (with `silenced`, `framesWritten`), `device_lost`, `read_error`, `write_error`, `capture_stopped` (with `reason`, `droppedBlocks`, `frames`, `durationMs`). The service adds `capture_file`, `stop_requested` (with `cause`: USER, DEVICE_DETACHED or ROUTE_MISMATCH), `stop_timeout`, `stop_abort` (with `at`: watchdog or repeat), `start_refused`, `capture_failed` and `device_watch_failed`. `capture_stopped reason=REQUESTED` alone does not say who asked; read it together with `stop_requested`.

## Path B outline (not started)

`UsbManager` permission, `claimInterface(force = true)` to detach the kernel driver, `libusb_wrap_sys_device` on the fd, parse UAC2 descriptors, `SET_CUR` on the clock source, select the 24-bit alt setting, isochronous IN transfer ring, unpack 3-byte samples. Requires the NDK and a project path without spaces.
