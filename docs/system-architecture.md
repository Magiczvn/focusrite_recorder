# System Architecture

## Signal path (Path A)

```
Scarlett Solo (UAC2) --USB--> kernel snd-usb-audio --> Samsung USB audio HAL
   --> AudioFlinger record thread (may resample / convert format)
   --> AudioRecord (ENCODING_PCM_FLOAT, preferred device = USB)
   --> capture thread --> bounded queue --> writer thread --> WAV PCM 16-bit, or float32 for diagnostics encodings (MediaStore)
                     \--> LevelMeter (peak per channel) --> UI state
```

Everything left of `AudioRecord` is outside the app's control. Path A can choose the source, the requested format and the file encoding; it cannot stop the HAL or AudioFlinger from resampling or reducing bit depth. That limit is what Phase 05 measures.

## Components

| Component | Responsibility | Threading |
|---|---|---|
| `audio/UsbInputDevices` | Enumerate USB inputs (`TYPE_USB_DEVICE`, `TYPE_USB_HEADSET`), expose supported rates/channels/encodings, register `AudioDeviceCallback` for attach/detach | Main |
| `audio/CaptureRecordFactory` | Build the 2-channel `AudioRecord` in the configured encoding (float, PCM_32, PCM_24_PACKED) and layout (stereo or index mask), resolve the source, size the buffer, pin the device; source AUTO tries UNPROCESSED, then VOICE_RECOGNITION (`candidateSources`)  Caller's thread |
| `audio/PcmBlockReader` | Read one block and expose it as float; integer encodings are converted in preallocated buffers (`PcmConversion`, pure) | Capture thread |
| `audio/UsbCaptureEngine` | One capture session at a time: routing listener, read loop, device-format query, emit `CaptureEvent`s | Own thread, `THREAD_PRIORITY_URGENT_AUDIO` |
| `audio/WavWriter` | Pooled block buffers (at most `queueCapacity`, no per-block allocation once warm) written to every `WavOutput` of the session; 16-bit PCM or float32 (`SampleFormat`); periodic header rewrite; counts dropped blocks. A size limit is checked on all files before any is written, so they stay the same length; failures name the file | Own thread |
| `audio/WavParts` | The current part's `WavTrack`s and the switch to the next part between two blocks (`Rotation`: every `partFrames`, or when a file would pass the size limit). The next part is opened before the current one is finalised, so a failed open leaves it final and stops the capture | Writer thread |
| `audio/WavTrack` | One output file: the whole interleaved stream or one channel de-interleaved to mono (`WavOutput.sourceChannel`); header, data position, finalisation | Writer thread |
| `audio/WavHeader` | 44-byte RIFF/WAVE header for PCM_16 (tag 1) and FLOAT_32 (tag 3) | n/a |
| `audio/LevelMeter` | Peak per channel per block, clip counter | Called on capture thread, lock-free publish |
| `audio/CaptureEvent` | Sealed type for started / device format / routing changed / device lost / read error / write error / stopped | n/a |
| `audio/CaptureLog` | Formats events as `event key=value` lines and writes them to logcat | Main |
| `service/CaptureService` | Foreground service (`microphone`), owns engine lifecycle, notification, stop action, device-detach and wrong-route stops | Main + engine threads |
| `service/CaptureState` | Process-scoped `StateFlow`s for status and metrics; outlives the service instance | Main |
| `service/CaptureStatus` | Status model and pure reducer over `CaptureEvent`; decides when a route change must stop the capture | n/a |
| `storage/RecordingStore` | Create one part's MediaStore entries under `Recordings/UsbCapture` (`<session>[-partNN][-mic\|-inst].wav` per `OutputMode`), all or none; return read-write `FileChannel`s |
| `service/CaptureSessionFiles` | `openSession`: create part 1 and the `WavWriter` whose `Rotation` creates later parts on the writer thread and reports them to the service | Caller's thread, then writer thread | Caller's thread |
| `ui/CaptureConnection` | Service binding and attached USB inputs, shared by both ViewModels | Main |
| `ui/RecorderViewModel`, `ui/RecorderScreen` | One-tap recording from the first USB input with saved `RecorderSettings` (output mode, part length; 48 kHz, 16-bit, source AUTO); elapsed time from frames written; plain-language messages (`RecorderUiState`) | Main (Compose) |
| `ui/MeterState`, `ui/LevelMeterBar` | Meter display state from `CaptureMetrics` (fall rate, 2 s peak hold, clip latch, gain hint against the -12..-6 dBFS band; pure) and its LED-segment Canvas meter and dB scale | Main (Compose) |
| `ui/AppNavigation` | Bottom navigation with icons: Record, Library, Diagnostics | Main (Compose) |
| `ui/AppTheme`, `ui/AppIcons`, `ui/RecordButton` | Dark ember colour scheme (launcher icon in `res/mipmap-anydpi` uses the same palette), typography (tabular figures) and shapes; the app's vector icons; the transport button and REC lamp. `Panel`, `SectionTitle` and `Banner` (in `CaptureStatusPanel.kt`) are the shared building blocks | Main (Compose) |
| `ui/Notices`, `ui/NameDialog` | One-shot notices from a view model shown as toasts (`NoticeToasts`, collected once in `MainActivity`); the shared name dialog used after Stop on the Record tab and for Library rename | Main (Compose) |
| `ui/RecordingsViewModel`, `ui/RecordingsScreen`, `ui/PlaybackController`, `ui/PlaybackOutput` | Sessions list (reloads on MediaStore changes, debounced), one `MediaPlayer` (stops when a capture starts; output pinned with `setPreferredDevice` to the USB interface or the phone speaker, saved choice, switchable while playing), rename, share (read grant per URI), trash through the system request | Main; loading on IO |
| `storage/RecordingRepository`, `storage/RecordingSessions` | Query the app's own items in `Recordings/UsbCapture`, probe each WAV header, group `<session>[-partNN][-mic\|-inst].wav` into sessions (pure), rename a whole session, build the trash request | IO |
| `audio/WavHeaderReader` | Chunk-walking RIFF/WAVE parser: format, rate, data offset, declared vs available data, `isComplete` (pure) | n/a |
| `ui/DiagnosticsViewModel` | Bind to the service for commands, merge `CaptureState`, device list, selections and permissions into UI state, run pending autostart | Main |
| `ui/AutostartRequest`, `ui/AutostartPolicy` | Parse debug launch extras; decide wait / start / drop for a pending request (pure) | n/a |
| `service/MetricsPublisher` | Poll meter and writer every 100 ms into `CaptureState` | Main |
| `ui/DiagnosticsScreen` | Device picker, requested rate/source, start/stop, reported vs requested format, routed device, peaks, dropped blocks | Main (Compose) |

## Key behaviours

- **Source selection:** `UNPROCESSED` when `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` is `"true"`, otherwise `VOICE_RECOGNITION`. The harness also lets the tester force `MIC` to compare.
- **Routing check:** after `startRecording()`, compare `AudioRecord.routedDevice.id` with the requested device; every later change is reported through `OnRoutingChangedListener`, matching or not.
- **Stereo only:** the harness always requests 2 channels. A mono request on a 2-input interface would be a framework downmix of both inputs.
- **Sessions:** a new capture cannot start until the previous capture thread has exited; `join` reports that.
- **Device loss:** `ERROR_DEAD_OBJECT` ends the capture with `device_lost`; a detach callback or a route change to another known device makes the service stop it with `stop_requested cause=DEVICE_DETACHED|ROUTE_MISMATCH`. Either way the header is finalised. An unknown (null) route only sets a warning.
- **File state:** `CaptureStatus.fileIsFinal` is true only in phase `FINISHED` with no stop timeout, no `WRITE_ERROR` and no `writerFailure` on `Stopped`.
- **Stop confirmation:** a stop is confirmed by the `Stopped` event (phase `FINISHED`). If the capture thread has not exited after 3 s the status carries `stopTimedOut` and the file must not be treated as final.
- **Crash safety:** header rewritten every 2 s with a positional write. The MediaStore entry is not created with `IS_PENDING`, so a file from a killed process stays visible and pullable.
- **4 GB limit:** 16-bit stereo at 48 kHz is about 0.69 GB/hour (6.2 h to the limit); float32 doubles that. At the WAV limit the writer stops with `WavSizeLimitException`, the engine reports `WriteError` and the capture ends with a valid file; file rotation is out of scope until after the Phase 05 gate.
- **Route leaving the USB input:** One UI reroutes an open `AudioRecord` to the built-in mic on unplug instead of returning `ERROR_DEAD_OBJECT`. The routing listener marks the session `routedAway`; the read loop discards blocks from then on, and the service stops on the `RoutingChanged` or detach event.
- **Writer ownership:** once `UsbCaptureEngine.start` returns, the engine owns the `WavWriter` and closes it when the read loop ends. If `start` throws, the caller closes it.

## Observability

All events go to logcat under the tag `UsbCapture` as `event key=value ...` lines, one per event, never per audio block. Events: `capture_started`, `device_format` (device-side rate, channels, encoding, effects from `AudioRecordingConfiguration`) or `device_format_unavailable`, `routing_changed` (with `matchesRequested`, `framesWritten`), `device_lost`, `read_error`, `write_error`, `capture_stopped` (with `reason`, `droppedBlocks`, `frames`, `durationMs`). The service adds `capture_file`, `stop_requested` (with `cause`: USER, DEVICE_DETACHED or ROUTE_MISMATCH), `stop_timeout`, `start_refused`, `capture_failed` and `device_watch_failed`. `capture_stopped reason=REQUESTED` alone does not say who asked; read it together with `stop_requested`.

## Path B outline (not started)

`UsbManager` permission, `claimInterface(force = true)` to detach the kernel driver, `libusb_wrap_sys_device` on the fd, parse UAC2 descriptors, `SET_CUR` on the clock source, select the 24-bit alt setting, isochronous IN transfer ring, unpack 3-byte samples. Requires the NDK and a project path without spaces.
