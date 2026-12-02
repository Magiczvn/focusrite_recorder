# Phase 01: Toolchain and project scaffold

## Context Links
- [plan.md](plan.md), `CLAUDE.md` (Toolchain section), `docs/code-standards.md`

## Overview
- Priority: P0 (blocks everything)
- Status: Complete (2026-12-02), verified by assembleDebug, testDebugUnitTest (no tests yet) and lintDebug; not installed on a device
- An empty Compose app that builds, with the manifest and permissions the harness needs.

## Key Insights
- State on 2026-12-02: no system JDK, no Android SDK, no adb. IntelliJ's JBR 21 and a cached Gradle 8.7 distribution exist but are not the target toolchain.
- Pins follow the pre-existing toolchain at `D:/Tools/android-build` (JDK 17, Gradle 8.7, SDK 34), because Android Studio 2026.2.2 had not installed an SDK and its JBR 25 cannot run Gradle 8.7. Versions: AGP 8.5.2, Kotlin 2.0.20, Compose BOM 2024.06.00.
- Project path has a space; fine for Gradle/AGP, not for the NDK.

## Requirements
- Functional: `assembleDebug` produces an installable APK showing a placeholder screen.
- Non-functional: reproducible build through the Gradle wrapper; version catalog; no unused dependencies.

## Architecture
Single `app` module, Kotlin + Compose, `minSdk 31`, package `com.androidrecorder.capture`.

## Related Code Files
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, wrapper files, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/androidrecorder/capture/MainActivity.kt`, `app/src/main/res/values/strings.xml`
- Modify: `CLAUDE.md` (Toolchain block), `.gitignore` if needed

## Implementation Steps
1. Detect the toolchain: Android Studio JBR path, SDK path, installed platforms and build-tools, `adb version`. Replace the Toolchain block in `CLAUDE.md` with the real paths.
2. Pin AGP, Kotlin, Compose BOM and Gradle wrapper versions compatible with the installed SDK; record them in `gradle/libs.versions.toml`.
3. Generate the wrapper and the Gradle files. `local.properties` holds `sdk.dir` and stays untracked.
4. Manifest: `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`. No `INTERNET`. Enable `buildConfig`.
5. Placeholder `MainActivity` with a Compose `Text`.
6. Run `assembleDebug`, `testDebugUnitTest`, `lintDebug`; fix everything reported.
7. If the user wants version control: `git init` (ask first).

## Todo List
- [x] Toolchain detected and written into `CLAUDE.md`
- [x] Versions pinned in the catalog
- [x] Gradle project and wrapper created
- [x] Manifest and permissions
- [x] Placeholder activity
- [x] assembleDebug / unit tests / lint green

## Success Criteria
All three Gradle tasks pass from a clean checkout; APK installs if a device is attached.

## Risk Assessment
- Version mismatch between AGP, Kotlin and Compose: resolve from current docs, not memory.
- Windows path with a space breaking a tool: quote paths; if a tool still fails, report it rather than moving the project silently.

## Security Considerations
No network permission. No signing config or keystore in the repo.

## Next Steps
Phase 02.
