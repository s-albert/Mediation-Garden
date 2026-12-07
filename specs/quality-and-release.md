# Quality and Release Specification

## 1. Build environment

- Android Studio version must support Android Gradle Plugin 9.5.1.
- Use JDK 21 for Gradle and install Android SDK Platform 36.
- Minimum supported Android version is 8.0 (API 26).
- The project uses the checked-in Gradle 9.8.2 wrapper.

## 2. Local verification commands

On Windows:

```text
gradlew.bat assembleDebug testDebugUnitTest lintDebug
```

On macOS/Linux:

```text
./gradlew assembleDebug testDebugUnitTest lintDebug
```

The debug APK is emitted at `app/build/outputs/apk/debug/app-debug.apk`.

## 3. Test coverage

- `SessionEngineTest` covers preparation and pause accounting, duration completion, open-ended stop, sequence transitions, exact-boundary intervals, and coalescing missed interval ticks.
- `SmokeInstrumentation` covers navigation, bundled audio decoding, backup idempotence and invalid archive rejection, service pause/resume, activity recreation, one log insertion per session, and service cleanup. Garden checks cover navigation, tools, rendering, undo/redo, saved-state restore, and clearing.
- Device/CI instrumentation requires a compatible emulator or attached Android device and Android test APK installation.

## 4. Release acceptance

Before publishing a release:

- Build app and Android test APKs, run unit tests and Android lint, and review warnings.
- Exercise core timer flows on API 26+ devices, including locked-screen behavior, notification controls, audio focus interruption, and process recovery.
- Verify document-picker import/export, including any cloud provider workflows the release intends to support.
- Verify real purchase, cancellation, pending payment, restore, acknowledgement, and refund/revocation behavior through a configured Google Play testing track.
- Keep a signed release artifact and ensure package ID remains `at.koan.meditationgarden`.

## 5. Google Play add-on configuration

The Sequence Builder add-on requires an active one-time, non-consumable product with ID `sequence_builder`, configured in Play Console with a purchase option and regional availability. Price is obtained from Google Play and is not hard-coded. Test accounts must install through a Play testing track to validate checkout and ownership restoration.

The implementation relies on purchase results returned by the Play Billing client and has no server-side token verification or real-time developer notification handler. Production fraud detection and prompt refund handling therefore require a future backend integration; a local debug build cannot validate Play catalog availability or checkout.

## 6. Known verification limits

The repository's `VALIDATION.md` reports successful builds, tests, lint, and Android test APK compilation for previous delivered builds, but some device smoke runs could not execute in the recorded sandbox because emulator acceleration or `adb.exe` launch was unavailable. Physical-device checks remain appropriate for audio focus, Bluetooth/headphones, cloud document providers, and manufacturer-specific battery restrictions.

