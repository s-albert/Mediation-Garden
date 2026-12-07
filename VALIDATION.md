# Validation

## Kotlin migration — 2026-10-30

- Converted all six production classes and both test classes to Kotlin; no Java source files remain.
- Enabled AGP 9.4.1 built-in Kotlin; removed the separate Kotlin Android plugin and legacy opt-outs.
- Toolchain: Gradle 9.8.2, JetBrains JDK 21, Android SDK 36; JVM bytecode target remains 17.
- Passed: `assembleDebug`, `testDebugUnitTest`, `lintDebug`, `assembleDebugAndroidTest`.
- All five timer tests passed, with zero failures, errors, or skipped tests.
- Lint: zero errors, five warnings, seven hints. Existing Gradle option deprecation warnings remain.
- Both the app and instrumentation APK were built. Device smoke execution was not verified: the
  sandbox denied launching the installed `adb.exe`.
- Application ID, preference keys, backup schema, resources, and original audio assets are unchanged.

## Earlier Java build validation

The Android app and device-test APK compile with Android SDK 36, AGP 8.13.2,
Gradle 8.13, and JDK 17/21.

The latest automated results are attached to [pull request #1](https://github.com/s-albert/MeditationGarden/pull/1).
CI builds both APKs, runs the timer unit tests and Android lint, then runs
SmokeInstrumentation on an Android API 35 emulator. The workflow also captures an app screenshot
and packages a clean Android Studio project.

## Timer tests

The five SessionEngine tests passed locally with zero failures/errors:
preparation and pause accounting; sequence transitions and exact-boundary signals;
open-ended stop; stopping during preparation; and missed-tick coalescing.

## Recordings

All five bundled .wav files were checked against the original repository's Git blob hashes.
They match byte-for-byte.

## Local environment

The local APK uses an isolated temporary debug signing key. An Android Studio build with another
debug key may require uninstalling the delivered APK first; export app data before changing builds.

The local sandbox prevents lint from writing its reports and prevents the emulator from using
hardware acceleration. Full lint and device smoke checks therefore run in GitHub CI.
No changes to Windows virtualization or system settings are needed to build the app.

## Remaining device coverage

Physical-device testing is still appropriate for calls/audio focus, Bluetooth and headphones,
cloud document providers, and vendor-specific battery restrictions. The device smoke test covers
navigation, audio decoding, backup validation/idempotence, pause/resume, Activity recreation,
one log entry per session, and cleanup after stopping.

## Zen Garden integration — 2026-10-28

- JDK: JetBrains Runtime 17.0.14.
- Passed: assembleDebug, testDebugUnitTest, lintDebug, assembleDebugAndroidTest.
- Added device checks for Zen Garden navigation, all three gesture tools, canvas rendering,
  undo/redo, saved drawing/settings restoration and clearing. Existing garden preferences
  are restored after the check.
- Device checks were not executed: no device is attached and Pixel_9a emulator startup
  fails because hardware acceleration is unavailable in this environment.
- Garden storage is independent of the existing JSON backup format.

Two-finger rake alignment: debug build, unit tests and lint passed; updated instrumentation APK compiled. Added checks for changing finger angles, non-square canvas coordinates, stable pointer IDs, finger handoff, preserved earlier grooves and one-step undo. Device execution remains unverified because hardware acceleration is unavailable.
