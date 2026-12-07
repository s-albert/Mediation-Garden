# Product Specification

## 1. Product summary

Meditation Garden is an offline-first Android application for timing meditation sessions, organizing reusable session profiles, recording practice history, reading chants, and creating a touch-operated Zen garden. A one-time Google Play purchase unlocks the sequence builder.

The Android app is a Kotlin port of the Windows Phone Meditation Garden project. Android JSON backups and chant text files are supported; the original Windows Phone backup formats and several platform-specific features are not.

## 2. Users and platform

- Intended user: an individual who practices meditation and wants configurable timers, locally saved settings, and practice history.
- Platform: Android 8.0 or later (API 26+).
- Application ID: `at.koan.meditationgarden`.
- Minimum SDK: 26; target and compile SDK: 36.
- The app requests no network permission. Google Play Billing is used for the paid sequence add-on.

## 3. Functional requirements

### 3.1 Meditation timer

The user can start a session from a saved profile in one of three modes:

- **Duration:** run for a configured duration from 1 minute through 24 hours.
- **Open end:** continue until the user stops the session.
- **Until time:** end at the next occurrence of a selected local time. If preparation would finish at or after that target, use the following day.

Routines can configure a preparation delay, start/end/interval sounds and repeat counts, fixed interval duration, volume, vibration, local/background audio, audio looping, and shake-to-play-mokugyo behavior. Sound and vibration can be disabled. Five bundled recordings provide small and large singing bowls, woodblock, mokugyo, and mokugyo crescendo. Sound signal preview buttons display custom vector icons (Tiny singing bowl "u", Big singing bowl "U", Woodblock "=").

Preparation and paused time do not count toward meditation time. Losing audio focus pauses the session. The foreground notification provides pause, resume, and stop controls. A user-started session can continue while the screen is locked. Starting and ending signals follow each profile's configured settings.

Sessions shorter than one second are omitted from history. Stopping an open-ended session records it. A process interruption is recovered on the next launch as an incomplete session using the last checkpoint; the checkpointing design can omit up to 15 seconds of active time.

Right after completing the 3rd meditation session or generating the 2nd 3D AI garden image, the app prompts the user asking kindly for a 5-star rating on the Google Play Store with options to rate, delay, or dismiss.

### 3.2 Routines and sequences

- Routines can be saved and reused, with per-routine timer and sound settings.
- Top actions include "New Routine..." and "Delete all" (with confirmation "Do you really want to delete all routines?", disabled when no routines exist).
- Individual routine cards display icon-only action buttons for Start, Edit, and Delete.
- A first run creates a short duration profile and an open-ended profile.
- The sequence builder combines up to 20 saved duration profiles in order. Sequence steps must use duration mode.
- The sequence builder modal features an inline routine picker with an icon-only Add button, a grouped Routine Steps section where the last step entry has an icon-only Remove button to its right, a "Clear the whole sequence" button (disabled when empty, asking "Are you sure to clear the whole sequence?"), and "Back" / "Start" dialog buttons.
- The sequence builder is gated by the non-consumable Google Play product `sequence_builder`.
- Ownership is queried through Google Play when opening the feature and refreshed when the activity resumes. Pending purchases remain locked until confirmed; eligible purchases are acknowledged before unlock.
- Sequence entitlement is not included in backups and is not stored as a local entitlement.

### 3.3 Chants

Users can maintain chants, import and export UTF-8 `.txt` files, read chant text, adjust font size with a slider, and adjust the mokugyo rhythm (10–180 BPM) via a dedicated group slider and single-beat or start/stop rhythm controls in one row with icons while reading.
- Top action row includes "New...", "Import...", and "Delete all" (with confirmation "Do you really want to delete all chants?", disabled when no chants exist).
- Chant cards display a single row of icon-only action buttons for Read, Edit, Export Text..., and Delete.
- Chant rhythm and preview audio stop when leaving the reading view. The meditation timer continues independently.

### 3.4 Logbook

The app automatically records eligible sessions and supports adding manual meditation entries, notes, single-entry deletion, bulk deletion of all entries via a "Delete all" action (with confirmation dialog), totals, streaks, and daily activity bars. Individual log entry cards display icon-only action buttons for Notes and Delete. Logs have stable IDs and retain session name, start time, duration, completion status, and notes.

The logbook includes a calendar date filter under the top actions:
- Middle button displays selected date with calendar icon (`ic_calendar`) and opens `DatePickerDialog`.
- `<` and `>` buttons jump directly to the previous and next dates with recorded meditation entries (disabled when no earlier or later practice days exist).
- Adding a manual meditation automatically jumps the filter to that session's date so the newly added entry is immediately visible.
- Log entries are ordered by start timestamp descending (most recent first).

### 3.5 Zen Garden

The Zen Garden tab provides touch-based Rake, Stone, and Grass tools. Users can draw rake grooves, add stones by drawing a closed outline, and size grass patches by dragging. Rake settings include teeth, spacing, and angle. Undo, Redo, New, Rake Options, and 3D AI buttons use icon-only actions with accessibility descriptions. New clears the garden after confirmation.

Zen Garden 3D AI features:
- In 2D mode, the canvas height is `480dp`. In 3D AI mode, the view height reduces to `320dp` with full width (`CENTER_CROP`) and top/bottom margin padding (`16dp`).
- The "Back to 2D" button is positioned above the 3D image view.
- The image change request prompt input and "AI" refinement button are positioned directly below the 3D image view.
- Below the AI prompt controls, a dedicated action row provides "Export as PNG..." and "Export as JPG..." buttons with export icons (`ic_export`).

Garden drawing, history, and rake settings persist locally across navigation, rotation, and app restarts. Coordinates scale with the view size. A second finger can align the rake to the line between two fingers; lifting either finger continues the same drawing action at the last orientation. Garden data is separate from the profile/chant/logbook JSON backup.

## 4. Backup and privacy behavior

- Android JSON backup/restore is available through Android's document picker, including cloud document providers installed on the device.
- Backups include profiles, logs, and chants. Audio content URIs are not embedded; audio must be selected again on another device.
- Restore validates the complete archive before writing and merges records by stable ID to avoid duplicates.
- User data remains local unless explicitly exported. No cloud sync service is implemented by the app.

## 5. Out of scope / port differences

- Direct Microsoft Live/OneDrive authentication.
- Windows live tiles and pinned profile shortcuts.
- Flashlight effects and random interval signals.
- Import of Windows Phone XML/profile/database backups.
- Windows VR integration, clipboard photography, and XML garden preferences.
- Server-side Google Play purchase-token verification and refund notifications.
