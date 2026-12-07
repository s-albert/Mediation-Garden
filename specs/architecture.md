# Architecture Specification

## 1. Technical baseline

- Native Android application written in Kotlin, using Android Views.
- Package and namespace: `at.koan.meditationgarden`.
- Single Gradle application module: `:app`.
- Gradle wrapper: 9.8.2; Android Gradle Plugin: 9.5.1 in `app/build.gradle`.
- AGP built-in Kotlin support is used; do not add the separate Kotlin Android plugin.
- Java/Kotlin bytecode target: JVM 17. Build guidance specifies JDK 21 and Android SDK 36.
- Main dependencies include Google Play Billing 9.1.0; local unit tests use JUnit 4.13.2.

## 2. Main components

| Component | Responsibility |
|---|---|
| `MainActivity` | Main activity, navigation dispatcher, intent result handling, and volume key events; delegates tab rendering to screen classes. |
| `TimerScreen` | Renders the Timer tab UI, active timer status, routine selector, sequence launcher button, and sound signal previews. |
| `RoutineScreen` | Renders the Routines tab list, routine editing dialogs, and sequence builder modal. |
| `ChantScreen` | Renders the Chants tab list, chant editor with AI text modification, and reading view with Mokugyo rhythm controls. |
| `LogbookScreen` | Renders practice history logs, daily activity chart, and manual log entry dialogs. |
| `GardenScreen` | Renders the touch Zen Garden canvas, rake options dialog, and 3D AI view generator. |
| `SettingsScreen` | Renders the Settings/Backup tab for JSON export/import and AI provider API key configuration. |
| `UiHelpers` | Shared programmatic UI factory functions (`button`, `card`, `form`, `slider`, `iconOnlyButtons`, `topIconButtons`) used across screens. |
| `MeditationService` | Foreground session service, timer lifecycle, notification actions, audio/vibration, wake lock, and session checkpoint/finalization. |
| `SessionEngine` | Android-independent state machine for preparation, running, pause/resume, duration completion, sequence transitions, and interval events. |
| `Routine` | Timer routine model, defaults, validation, and JSON conversion. |
| `Store` | Private SharedPreferences-backed storage, session logs/checkpoints, JSON backup and restore. |
| `SequenceAddon` | Google Play Billing connection, ownership query, purchase, acknowledgement, restore, and unlock callback. |
| `ZenGardenView` | Canvas rendering and touch gestures for garden tools. |
| `SmokeInstrumentation` | Device-level smoke coverage for app flows and critical interactions. |

## 3. Runtime flow

1. `MainActivity` initializes local state through `Store` and `UiHelpers`, delegates tab rendering to dedicated screen classes (`TimerScreen`, `RoutineScreen`, `ChantScreen`, `LogbookScreen`, `GardenScreen`, `SettingsScreen`), and handles document intent results and volume key events.
2. Starting a timer hands the selected configuration to `MeditationService`.
3. The service runs `SessionEngine` on one thread with a monotonic clock. The engine emits start, interval, and end events to its listener.
4. The service presents an ongoing foreground notification and keeps a partial wake lock while the user-started session is active.
5. Session completion or stop persists a log entry and removes the interruption checkpoint.
6. The sequence builder is opened only after `SequenceAddon` confirms a purchased entitlement with Google Play.

## 4. Android manifest and permissions

The manifest declares notification permission, foreground-service permissions (including `specialUse`), wake lock, and vibration. `MainActivity` is the exported launcher activity. `MeditationService` is non-exported and declares its special-use foreground-service purpose as a user-started meditation timer.

The app disables Android automatic backup and declares data-extraction/backup rule resources. User-managed app export uses the document picker instead.

## 5. Design constraints

- Keep `SessionEngine` free of Android APIs so its time and state logic can be unit-tested deterministically.
- Timer clock calculations must be monotonic and pause-aware; wall-clock time is used only where the product semantics require a local until-time target or log timestamp.
- Persist profile, log, and chant data locally. Do not put audio file contents or purchase entitlement into JSON backups.
- Preserve the app ID, existing preference keys, backup schema, and original audio recordings when evolving the port.
- Background execution and billing behavior depend on Android OS and Google Play services; validate on real devices and Play test tracks where needed.
