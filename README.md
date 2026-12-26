# Meditation Garden for Android

Native Kotlin Android port of [s-albert/MeditationGarden](https://github.com/s-albert/MeditationGarden) as Meditation Garden.
Open this project folder in Android Studio.

## Run in Android Studio

1. Open the project folder containing settings.gradle.
2. Use JDK 21 for Gradle, such as OpenJDK 21.
3. Let Gradle sync and install Android SDK Platform 36 if prompted.
4. Choose an Android 8.0+ emulator or device, then Run **app**.

The project includes the Gradle 9.8.2 wrapper and uses Android Gradle Plugin 9.4.1.
Use an Android Studio version supporting AGP 9.4.
Kotlin compilation and its standard library are supplied by AGP's built-in Kotlin support; do not apply the separate `org.jetbrains.kotlin.android` plugin. No Windows Phone SDK, Visual Studio, or account is required.

Build from a terminal with JAVA_HOME pointing at JDK 21 and ANDROID_HOME at the Android SDK:

```text
gradlew.bat assembleDebug testDebugUnitTest lintDebug
```

On macOS/Linux use ./gradlew. The debug APK is app/build/outputs/apk/debug/app-debug.apk.
The first build requires an internet connection to obtain Gradle and Android build dependencies.

## Progressive Web App

The offline-capable web version is in `web/`. From that directory, run `npm ci` and then
`npm run dev`; `npm run typecheck`, `npm run test`, and `npm run build` provide local checks.
The `Deploy PWA to GitHub Pages` workflow builds it with the `/Meditation-Garden/` base path
and deploys the static output when changes reach `develop` (or when manually dispatched).
GitHub Pages must use GitHub Actions as its publishing source.

All production code, timer unit tests, and device smoke tests are Kotlin (.kt). Sources remain
in the standard app/src/main/java, app/src/test/java, and app/src/androidTest/java directories,
which support Kotlin. Gradle build scripts remain Groovy. The application ID is
`cc.koanwaves.meditationgarden`; Kotlin source packages retain their original namespace.

## Included

- Duration, open-ended, and until-time meditation.
- Ordered sequences of up to 20 saved duration routines.
- Preparation delay, start/end strikes, and fixed interval signals.
- All five original recordings: small/big singing bowls, woodblock, mokugyo, crescendo.
- Sound volume, vibration, shake-to-mokugyo, and optional local/background audio with repeat.
- Foreground timer notification with pause/resume and stop; sessions continue with a locked screen.
- Saved routines with per-routine settings.
- Editable chants, UTF-8 .txt import/export, and adjustable mokugyo rhythm while reading.
- Automatic logbook, manual past entries, notes, deletion, totals, streak, and daily activity bars.
- JSON backup/restore through Android's file picker, including installed cloud document providers.
- Restore validates the archive before one atomic write and merges stable IDs without duplicating entries.

## Behavior and differences from Windows Phone

- Direct Microsoft Live/OneDrive authentication is replaced by Android's document picker.
  Install a cloud provider's Android app to expose its locations in the picker.
- Windows live tiles, custom pinned profile shortcuts, flashlight effects, and random interval
  signals have not been ported.
- Existing Windows Phone .profile/XML/database backups are not imported. Android JSON backups
  and existing chant .txt files are supported.
- Until-time sessions target the next occurrence of the chosen local time, fixed when starting.
  If that time is before the preparation delay ends, the target moves to tomorrow.
  Sequence steps must use duration mode.
- Preparation and paused time do not count as meditation. Stopping an open-ended session logs it.
  Sessions below one second are omitted.
- The new application ID installs separately from `at.koan.meditationgarden` and does not
  automatically transfer its data. Export routines, chants, and the logbook from the old app and
  restore them in the new app. Garden data and AI API keys are not included in that backup.
- Audio files are referenced by Android content URI rather than embedded in backups. Select them
  again after restoring on another device. Sound follows the device's media volume.
- Losing audio focus pauses the session. Resume deliberately after a call or other audio interruption.
- If Android kills the app process, the next launch records the last checkpoint as interrupted,
  with up to 15 seconds of active time missing; it does not silently restart a session.
- A partial wake lock keeps the timer accurate during a user-started session. End open-ended
  sessions when finished.
- Chants rhythm/preview stops when leaving the app; the meditation timer is independent.
- The app requests network access for optional AI features. When used, these send the relevant
  chant text or garden image to the selected provider. Other practice data stays local unless
  the user explicitly exports it.

## Validation

SessionEngineTest covers preparation, pause accounting, duration completion, open-ended stop,
sequence transitions, exact-boundary intervals, and missed-tick coalescing.

A device smoke runner is included. Build/install both APKs, then run:

```text
gradlew.bat assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w cc.koanwaves.meditationgarden.test/at.koan.meditationgarden.SmokeInstrumentation
```

It checks navigation, decoding all five audio assets, backup idempotence and rejection,
service pause/resume, Activity recreation, single log insertion, and service cleanup.
It removes the log entry it creates.

See VALIDATION.md for results from the delivered build. Physical-device checks of audio focus,
Bluetooth/headphones, document providers, and vendor battery management are still recommended.

## License

This project, including its source code and bundled assets, is licensed under the GNU General
Public License, version 3 or (at your option) any later version (GPL-3.0-or-later). See
[LICENSE](LICENSE) for the license text. Copyright remains with the respective owners.

## Source recordings

The files in app/src/main/assets are copied byte-for-byte from WindowsPhoneApplication/Sounds
in the original repository.

## Zen Garden

The separate Zen Garden tab adapts the supplied WebMoment ZenGarden desktop project
(`ZenGardenControl/Ground.cs`, `Rechen.cs`, `Stone.cs`, `Grass.cs`, and `Preferences.cs`)
to a native Android canvas. Drag with Rake to make grooves; select Stone and draw a
closed outline, or select Grass and drag to size a patch. Rake options set teeth,
spacing and angle. Undo/redo applies to all three tools. New clears the garden after
confirmation. The drawing, history and rake settings save locally across navigation,
rotation and restarts. Stones cover grooves. The garden uses proportional coordinates
so it fits the view after resizing.

Desktop keyboard/mouse controls are replaced by touch tools. Windows VR integration,
clipboard photography and XML preferences are not ported. Garden data is local and
is currently separate from the routines/chants/logbook JSON backup.

While raking, place a second finger on the garden to align the rake with the line between your fingers. Move either finger to turn the rake; lift either finger to continue drawing with one finger at the last orientation. One gesture remains one undo action.
