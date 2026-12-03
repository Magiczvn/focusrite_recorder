# Phase 12: CameraX setup, permission, Video tab with preview

## Context links
- [plan.md](plan.md), `ui/AppNavigation.kt`, `RecordPermissionRequester.kt`, `gradle/libs.versions.toml`

## Overview
Priority: high | Status: Complete 2026-12-03 (build, 138 tests, lint pass; device check on the S22 passed)
Add CameraX, the `CAMERA` permission and a Video tab (between Record and Library) that shows the back-camera preview and the same input meters as the Record tab.

## Key insights
- CameraX audio stays off (`withAudioEnabled()` is never called), so the camera never opens a mic and cannot compete with `AudioRecord`.
- `compileSdk 34` limits the CameraX line; pin `1.3.4` (camera-core, camera-camera2, camera-lifecycle, camera-video, camera-view).

## Requirements
- Functional: permission request with a clear denial state; preview; switch front/back lens; meters and USB status visible.
- Non-functional: preview starts in under 1 s; no change to the audio capture code.

## Architecture
`VideoScreen` (Compose, hosts `PreviewView` via `AndroidView`) -> `VideoViewModel` -> `CameraController` (binds Preview + VideoCapture to the activity lifecycle). Meters come from the existing `CaptureConnection`/`MeterState`.

## Related code files
- Modify: `libs.versions.toml`, `app/build.gradle.kts`, `AndroidManifest.xml` (`CAMERA`, `<uses-feature android:name="android.hardware.camera" android:required="false"/>`), `AppNavigation.kt`, `MainActivity.kt`
- Create: `ui/VideoScreen.kt`, `video/CameraController.kt`, `CameraPermissionRequester.kt`. `VideoViewModel` moved to phase 13: no state needs it yet

## Implementation steps
1. Add the CameraX pins and dependencies; build to confirm the AAR metadata check passes on SDK 34.
2. Manifest permission and optional camera feature.
3. `CameraController`: bind/unbind, lens switch, exposes errors as state.
4. Video tab with preview, lens button, meters, USB status line.
5. Permission flow mirroring the audio one.

## Todo list
- [x] Dependencies build on SDK 34 (CameraX 1.3.4, no AAR metadata error)
- [x] Permission flow and denial message (asked from the tab only, not at launch)
- [x] Preview and lens switch
- [x] Meters on the Video tab (idle until a take records; live meters come with phase 13)
- [x] Device check on the S22 (2026-12-03):
  - Camera permission not asked at launch; the tab asks; two denials show "Open settings", which opens the app details; granting and returning shows the preview.
  - Back and front lenses open; `dumpsys media.camera` shows the preview and video streams both 1920x1080 (16:9) and the 963+ preview frames flowing.
  - The camera closes when another tab is shown and on Home (no client in `dumpsys media.camera`), and reopens on return.
  - Record-tab take afterwards: 20 s, UNPROCESSED path routed to the Scarlett, `PCM_16BIT`, 0 dropped blocks; analyze-wav: 16-bit grid, header consistent, no clipping.
- Found and fixed on the device: the preview was black because `PreviewView` defaulted to a SurfaceView, which sits under the window and was covered by the Box background; it now uses COMPATIBLE (TextureView). The preview stream was 4:3 (1440x1080) while the video is 16:9; the preview now asks for 16:9 so it frames what is recorded.
- Known, left for phase 13: the chosen lens resets to back when leaving the tab (tab content is not kept); `VideoViewModel` will hold it.

## Success criteria
Preview shows on the S22; a Record-tab take still passes the usual analyze-wav check.

## Risk assessment
- CameraX 1.3.4 vs SDK 34 mismatch: fall back to 1.3.x or raise the toolchain as a separate decision.
- APK size grows (~1-2 MB): acceptable.

## Security considerations
Camera permission requested only from the Video tab; no `INTERNET`, no storage permission (MediaStore only).

## Next steps
Phase 13.
