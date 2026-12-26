---  
You:  
create a plan for the migration
Call: read_file(absolutePath=C:\Users\koan\Repos\Meditation-Garden\app\src\main\java\at\koan\meditationgarden\Store.kt)
Response:
package at.koan.meditationgarden

import android.content.Context
import org.json.JSONObject
import org.json.JSONException
import android.content.SharedPreferences
import org.json.JSONArray
import java.lang.IllegalStateException
import java.util.ArrayList
import java.util.Arrays
import java.util.HashSet
import java.util.UUID

class Store(c: Context) {
private val prefs: SharedPreferences

      init {
          prefs = c.getSharedPreferences("meditationgarden", Context.MODE_PRIVATE)
      }
  
      private fun array(key: String?): JSONArray {
          try {
              return JSONArray(prefs.getString(key, "[]"))
          } catch (e: JSONException) {
              throw IllegalStateException(
                  "Cannot read " + key + ". Export your data before resetting.",
                  e
              )
          }
      }
  
      fun routines(): MutableList<Routine> {
          if (!prefs.contains("profiles")) {
              val p = Routine()
              p.name = "Short meditation"
              val q = Routine()
              q.name = "Free meditation"
              q.mode = 1
              saveRoutines(Arrays.asList<Routine>(p, q))
          }
          val list: MutableList<Routine> = ArrayList<Routine>()
          val a = array("profiles")
          try {
              for (i in 0..<a.length()) list.add(Routine.Companion.from(a.getJSONObject(i)))
          } catch (e: JSONException) {
              throw IllegalStateException(e)
          }
          return list
      }
  
      fun saveRoutines(list: List<Routine>) {
          val a = JSONArray()
          for (p in list) a.put(p.json())
          save("profiles", a)
      }
  
      fun sequence(): MutableList<Routine> {
          val list: MutableList<Routine> = ArrayList<Routine>()
          val a = array("sequence")
          try {
              for (i in 0..<a.length()) list.add(Routine.Companion.from(a.getJSONObject(i)))
          } catch (ignored: JSONException) {
          }
          return list
      }
  
      fun saveSequence(list: List<Routine>) {
          val a = JSONArray()
          for (p in list) a.put(p.json())
          save("sequence", a)
      }
  
      fun logs(): JSONArray {
          return array("logs")
      }
  
      fun chants(): JSONArray {
          return array("chants")
      }
  
      fun saveChants(a: JSONArray) {
          save("chants", a)
      }
  
      fun saveLogs(a: JSONArray) {
          val list = mutableListOf<JSONObject>()
          for (i in 0 until a.length()) {
              val obj = a.optJSONObject(i)
              if (obj != null) list.add(obj)
          }
          list.sortByDescending { it.optLong("start") }
          val sorted = JSONArray()
          for (obj in list) sorted.put(obj)
          save("logs", sorted)
      }
  
      private fun save(key: String?, a: JSONArray) {
          check(prefs.edit().putString(key, a.toString()).commit()) { "Could not save data" }
      }
  
      fun addLog(name: String?, start: Long, duration: Long, completed: Boolean) {
          if (duration < 1000) return
          val a = logs()
          try {
              a.put(
                  JSONObject().put("id", UUID.randomUUID().toString()).put("name", name)
                      .put("start", start).put("duration", duration).put("completed", completed)
                      .put("notes", "")
              )
          } catch (e: JSONException) {
              throw IllegalStateException(e)
          }
          saveLogs(a)
      }
  
      fun finishSession(name: String?, start: Long, duration: Long, completed: Boolean) {
          val a = logs()
          if (duration >= 1000) {
              try {
                  a.put(
                      JSONObject().put("id", UUID.randomUUID().toString()).put("name", name)
                          .put("start", start).put("duration", duration).put("completed", completed)
                          .put("notes", "")
                  )
              } catch (e: JSONException) {
                  throw IllegalStateException(e)
              }
          }
          val list = mutableListOf<JSONObject>()
          for (i in 0 until a.length()) {
              val obj = a.optJSONObject(i)
              if (obj != null) list.add(obj)
          }
          list.sortByDescending { it.optLong("start") }
          val sorted = JSONArray()
          for (obj in list) sorted.put(obj)
          check(
              prefs.edit().putString("logs", sorted.toString()).remove("pendingName")
                  .remove("pendingStart")
                  .remove("pendingDuration").commit()
          ) { "Could not save session" }
      }
  
      @Throws(JSONException::class)
      fun backup(): String {
          routines()
          return JSONObject().put("format", "Meditation Garden Android").put("version", 1)
              .put("profiles", array("profiles")).put("logs", logs()).put("chants", chants())
              .toString(2)
      }
  
      /** Validate the entire archive before one atomic write; merge by stable IDs.  */
      @Throws(JSONException::class)
      fun restore(json: String) {
          val root = JSONObject(json)
          if ("Meditation Garden Android" != root.getString("format") || root.getInt("version") != 1) throw JSONException(
              "Unsupported backup. Select a Meditation Garden Android JSON backup."
          )
          val routines = root.getJSONArray("profiles")
          val logs = root.getJSONArray("logs")
          val chants = root.getJSONArray("chants")
          for (i in 0..<routines.length()) Routine.Companion.from(routines.getJSONObject(i))
          for (i in 0..<logs.length()) {
              val e = logs.getJSONObject(i)
              e.getString("id")
              e.getString("name")
              if (e.getLong("start") <= 0 || e.getLong("duration") <= 0 || e.getLong("duration") > 604800000L) throw JSONException(
                  "Invalid log entry"
              )
          }
          for (i in 0..<chants.length()) {
              val c = chants.getJSONObject(i)
              c.getString("id")
              c.getString("name")
              c.getString("text")
          }
          routines() // initialize defaults if needed
          val edit = prefs.edit()
          edit.putString("profiles", merge(array("profiles"), routines).toString())
          edit.putString("logs", merge(logs(), logs).toString())
          edit.putString("chants", merge(chants(), chants).toString())
          check(edit.commit()) { "Could not save restored data" }
      }
  
      @Throws(JSONException::class)
      private fun merge(old: JSONArray, incoming: JSONArray): JSONArray {
          val ids: MutableSet<String?> = HashSet<String?>()
          val result = JSONArray()
          for (i in 0..<old.length()) {
              val o = old.getJSONObject(i)
              ids.add(o.getString("id"))
              result.put(o)
          }
          for (i in 0..<incoming.length()) {
              val o = incoming.getJSONObject(i)
              if (ids.add(o.getString("id"))) result.put(o)
          }
          return result
      }
  
      fun checkpoint(name: String?, start: Long, duration: Long) {
          prefs.edit().putString("pendingName", name).putLong("pendingStart", start)
              .putLong("pendingDuration", duration).apply()
      }
  
      fun clearCheckpoint() {
          prefs.edit().remove("pendingName").remove("pendingStart").remove("pendingDuration").apply()
      }
  
      fun recover() {
          if (prefs.contains("pendingName")) {
              finishSession(
                  prefs.getString("pendingName", "Interrupted session"),
                  prefs.getLong("pendingStart", 0),
                  prefs.getLong("pendingDuration", 0),
                  false
              )
          }
      }
}

Call: read_file(absolutePath=C:\Users\koan\Repos\Meditation-Garden\app\src\main\java\at\koan\meditationgarden\Routine.kt)
Response:
package at.koan.meditationgarden

import org.json.JSONObject
import org.json.JSONException
import android.content.SharedPreferences
import org.json.JSONArray
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import java.lang.IllegalStateException
import java.util.UUID

class Routine {
var id: String = UUID.randomUUID().toString()
@JvmField
var name: String = "Meditation"
var audio: String = ""
@JvmField
var mode: Int = 0
var minutes: Int = 30
var untilHour: Int = 12
var untilMinute: Int = 0
var delaySeconds: Int = 0
var intervalMinutes: Int = 5
var startSound: Int = 0
var endSound: Int = 1
var intervalSound: Int = 2
@JvmField
var startCount: Int = 3
@JvmField
var endCount: Int = 1
var intervalCount: Int = 0
var volume: Int = 80
var vibration: Boolean = false
@JvmField
var sound: Boolean = true
var loop: Boolean = false
var shake: Boolean = false
fun json(): JSONObject {
val j = JSONObject()
try {
j.put("id", id).put("name", name).put("mode", mode).put("minutes", minutes)
.put("untilHour", untilHour).put("untilMinute", untilMinute)
.put("delaySeconds", delaySeconds)
.put("intervalMinutes", intervalMinutes).put("startSound", startSound)
.put("endSound", endSound)
.put("intervalSound", intervalSound).put("startCount", startCount)
.put("endCount", endCount)
.put("intervalCount", intervalCount).put("volume", volume)
.put("vibration", vibration)
.put("sound", sound).put("loop", loop).put("shake", shake).put("audio", audio)
} catch (e: JSONException) {
throw IllegalStateException(e)
}
return j
}

      fun copy(): Routine {
          try {
              return from(json())
          } catch (e: JSONException) {
              throw IllegalStateException(e)
          }
      }
  
      override fun toString(): String {
          return name
      }
  
      companion object {
          val MODES: Array<String> = arrayOf("Duration", "Open end", "Until...")
          val SOUNDS: Array<String> = arrayOf(
              "Tiny singing bowl",
              "Big singing bowl",
              "Mokugyo crescendo",
              "Mokugyo single-beat",
              "Woodblock"
          )
          @JvmField
          val FILES: Array<String> = arrayOf(
              "BellHigh.wav",
              "Bell.wav",
              "mokugyocres.wav",
              "Mokugyo.wav",
              "Wood.wav"
          )
  
          @Throws(JSONException::class)
          fun from(j: JSONObject): Routine {
              val p = Routine()
              p.id = j.getString("id")
              p.name = j.getString("name")
              p.mode = number(j, "mode", 0, 2, 0)
              p.minutes = number(j, "minutes", 1, 1200, 30)
              p.untilHour = number(j, "untilHour", 0, 23, 12)
              p.untilMinute = number(j, "untilMinute", 0, 59, 0)
              p.delaySeconds = number(j, "delaySeconds", 0, 600, 0)
              p.intervalMinutes = number(j, "intervalMinutes", 1, 300, 5)
              p.startSound = number(j, "startSound", 0, 4, 0)
              p.endSound = number(j, "endSound", 0, 4, 1)
              p.intervalSound = number(j, "intervalSound", 0, 4, 2)
              p.startCount = number(j, "startCount", 0, 10, 3)
              p.endCount = number(j, "endCount", 0, 10, 1)
              p.intervalCount = number(j, "intervalCount", 0, 10, 0)
              p.volume = number(j, "volume", 0, 100, 80)
              p.vibration = j.optBoolean("vibration")
              p.sound = j.optBoolean("sound", true)
              p.loop = j.optBoolean("loop")
              p.shake = j.optBoolean("shake")
              p.audio = j.optString("audio", "")
              if (p.name.trim { it <= ' ' }
                      .isEmpty() || p.name.length > 200 || p.id.isEmpty()) throw JSONException("Invalid routine name or ID")
              return p
          }
  
          @Throws(JSONException::class)
          private fun number(j: JSONObject, key: String?, min: Int, max: Int, fallback: Int): Int {
              val n = j.optInt(key, fallback)
              if (n < min || n > max) throw JSONException("Invalid " + key)
              return n
          }
      }
}

Call: read_file(absolutePath=C:\Users\koan\Repos\Meditation-Garden\app\src\main\java\at\koan\meditationgarden\SessionEngine.kt)
Response:
package at.koan.meditationgarden

import java.util.ArrayList
import java.util.function.LongSupplier
import kotlin.math.max
import kotlin.math.min

/** Monotonic, pause-aware clock. Has no Android dependencies. All calls use one thread.  */
class SessionEngine(steps: List<Step>, clock: LongSupplier, listener: Listener) {
enum class State {
IDLE, PREPARING, RUNNING, PAUSED, FINISHED
}

      class Step(duration: Long, delay: Long, interval: Long) {
          val duration: Long
          val delay: Long
          val interval: Long
  
          init {
              require(!(duration < 0 || delay < 0 || interval < 0)) { "Negative time" }
              this.duration = duration
              this.delay = delay
              this.interval = interval
          }
      }
  
      interface Listener {
          fun onStart(index: Int)
          fun onInterval(index: Int)
          fun onEnd(index: Int, elapsed: Long, completed: Boolean)
      }
  
      private val clock: LongSupplier
      private val listener: Listener
      private val steps: MutableList<Step>
      private var anchor: Long = 0
      private var accumulated: Long = 0
      private var nextInterval: Long = 0
      private var index = 0
      private var announced = false
      private var state = State.IDLE
  
      init {
          require(!steps.isEmpty()) { "Empty sequence" }
          this.steps = ArrayList<Step>(steps)
          this.clock = clock
          this.listener = listener
      }
  
      fun start() {
          if (state != State.IDLE) return
          begin()
          tick()
      }
  
      private fun begin() {
          anchor = clock.getAsLong()
          accumulated = 0
          announced = false
          nextInterval = steps.get(index).interval
          state = State.PREPARING
      }
  
      private fun total(): Long {
          return accumulated + (if (state == State.PAUSED || state == State.FINISHED || state == State.IDLE) 0 else max(
              0,
              clock.getAsLong() - anchor
          ))
      }
  
      fun elapsed(): Long {
          val active = max(0, total() - steps.get(index).delay)
          val limit = steps.get(index).duration
          return if (limit == 0L) active else min(limit, active)
      }
  
      fun delayRemaining(): Long {
          return max(0, steps.get(index).delay - total())
      }
  
      fun remaining(): Long {
          return if (steps.get(index).duration == 0L) 0 else max(
              0,
              steps.get(index).duration - elapsed()
          )
      }
  
      fun index(): Int {
          return index
      }
  
      fun state(): State {
          return state
      }
  
      fun active(): Boolean {
          return state == State.RUNNING || state == State.PREPARING || state == State.PAUSED
      }
  
      fun tick() {
          if (state != State.PREPARING && state != State.RUNNING) return
          val step = steps.get(index)
          if (total() < step.delay) return
          state = State.RUNNING
          if (!announced) {
              announced = true
              listener.onStart(index)
          }
          val active = elapsed()
          if (step.duration > 0 && active >= step.duration) {
              accumulated = total()
              state = State.FINISHED
              listener.onEnd(index, step.duration, true)
              if (++index < steps.size) {
                  begin()
                  tick()
              } else {
                  index = steps.size - 1
              }
              return
          }
          if (step.interval > 0 && active >= nextInterval) {
              // One bell on a delayed tick, never a burst of every missed interval.
              nextInterval = (active / step.interval + 1) * step.interval
              listener.onInterval(index)
          }
      }
  
      fun pause() {
          tick()
          if (state == State.RUNNING || state == State.PREPARING) {
              accumulated = total()
              state = State.PAUSED
          }
      }
  
      fun resume() {
          if (state != State.PAUSED) return
          anchor = clock.getAsLong()
          state = if (total() < steps.get(index).delay) State.PREPARING else State.RUNNING
          tick()
      }
  
      fun stop() {
          if (!active()) return
          val elapsed = elapsed()
          accumulated = total()
          state = State.FINISHED
          if (announced && elapsed > 0) listener.onEnd(index, elapsed, false)
      }
}

Call: read_file(absolutePath=C:\Users\koan\Repos\Meditation-Garden\specs\data-and-backup.md)
Response:
# Data and Backup Specification

## 1. Local persistence

`Store` persists app data in private SharedPreferences under the file name `meditationgarden`. JSON arrays are stored under the keys `profiles`, `sequence`, `logs`, and `chants`. An in-progress session checkpoint uses `pendingName`, `pendingStart`, and `pendingDuration`.

Garden data, garden history, and rake settings are stored locally by the garden implementation and are independent of the JSON export described here.

## 2. Routine model

Each profile has a stable UUID string `id`, a non-empty name of at most 200 characters, and the following settings:

| Field | Meaning / accepted range |
  |---|---|
| `mode` | 0–2: Duration, Open end, Until time. |
| `minutes` | 1–1200. |
| `untilHour`, `untilMinute` | 0–23 and 0–59. |
| `delaySeconds` | 0–600. |
| `intervalMinutes` | 1–300. |
| `startSound`, `endSound`, `intervalSound` | 0–4, mapped to five bundled recordings. |
| `startCount`, `endCount`, `intervalCount` | 0–10. |
| `volume` | 0–100. |
| `vibration`, `sound`, `loop`, `shake` | Boolean settings. |
| `audio` | Optional audio content URI string; the asset itself is not backed up. |

Routine JSON includes all fields. Missing optional/legacy fields use model defaults; invalid bounded values or an invalid name/ID cause validation failure.

## 3. Logs and chants

- Log entry fields: `id`, `name`, `start` (epoch milliseconds), `duration` (milliseconds), `completed` (boolean), and `notes`.
- Restore requires a non-empty ID and name, a positive start time and duration, and duration no greater than seven days.
- Chant entries require `id`, `name`, and `text`.
- Session entries under one second are not written.
- The checkpoint stores the active session name, start time, and current active duration for interrupted-session recovery.

## 4. JSON backup contract

An export is a UTF-8 JSON object with:

  ```json
  {
    "format": "Meditation Garden Android",
    "version": 1,
    "profiles": [],
    "logs": [],
    "chants": []
  }
  ```

The arrays contain the structures described above. The `sequence` collection, garden state, and external audio bytes are not included. Entitlement is checked with Google Play and is not part of local backup data.

## 5. Restore behavior and compatibility

1. Parse and validate the format identifier, version, and every profile, log, and chant before mutating storage.
2. Initialize default profiles if no profile collection exists yet.
3. Merge incoming records into existing collections by `id`; existing IDs are retained and incoming duplicates are skipped.
4. Commit profiles, logs, and chants together in one SharedPreferences editor commit.

Unsupported format/version, malformed JSON, or invalid entries reject the restore without applying a partial archive. The currently supported version is `1`. Windows Phone XML/profile/database backups are not compatible; import a Meditation Garden Android JSON archive instead.


Call: read_file(absolutePath=C:\Users\koan\Repos\Meditation-Garden\specs\product-spec.md)
Response:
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

Agent:  
Here is a phased plan to migrate **Meditation Garden** into a **React + TypeScript + Vite PWA** for Android and iOS while keeping the native Android app intact for F-Droid.

> [!NOTE]
> [product-spec.md](file:///C:/Users/koan/Repos/Meditation-Garden/specs/product-spec.md) is partially outdated: it still mentions Play Billing, rating prompts, and zero network permissions. The current Kotlin codebase has **removed** Play Billing and rating prompts, and includes optional BYOK AI (Gemini/OpenAI) over HTTPS — follow the current code rather than the stale spec.

---

## 1. Stack & Repository Strategy

- **Stack:** React + TypeScript + Vite (SPA, no SSR), `vite-plugin-pwa` (Workbox service worker + Web App Manifest), `idb` (IndexedDB wrapper), plain CSS with custom properties (or Tailwind CSS), and **Vitest** for unit tests.
- **Assets:** All 5 bundled audio files in [assets/](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/assets) total **~807 KB**, ideal for full offline precaching via the service worker:
    - `BellHigh.wav` (222 KB, index `0` — Tiny singing bowl)
    - `Bell.wav` (259 KB, index `1` — Big singing bowl)
    - `mokugyocres.wav` (245.3 KB, index `2` — Mokugyo crescendo)
    - `Mokugyo.wav` (31.4 KB, index `3` — Mokugyo single-beat)
    - `Wood.wav` (48.8 KB, index `4` — Woodblock)
- **Repo location:** Prefer a **sibling repo** (e.g., `Meditation-Garden-Web`) to keep F-Droid builds and Android tooling completely clean, or a `web/` subfolder if you prefer keeping code and [specs/](file:///C:/Users/koan/Repos/Meditation-Garden/specs) in one repo.

### Target Folder Layout

```text
src/
  core/           # Pure TS logic (no React/DOM where possible)
    models.ts     # Routine, LogEntry, Chant, Sequence, Checkpoint
    sessionEngine.ts
    store.ts      # IndexedDB persistence via idb
    backup.ts     # JSON v1 export/import + UUID merge + validation
    audioEngine.ts
    gardenEngine.ts
    aiClients/    # Gemini & OpenAI fetch() clients
  platform/       # Browser capability adapters + fallbacks
    wakeLock.ts
    vibration.ts
    motion.ts
    mediaSession.ts
    fileIo.ts
  screens/
    TimerScreen.tsx
    RoutinesScreen.tsx
    SequenceModal.tsx
    ChantsScreen.tsx
    LogbookScreen.tsx
    GardenScreen.tsx
    SettingsScreen.tsx
  components/     # Shared controls, bottom nav, icons, dialogs
  styles/
```

---

## 2. Android → Web Component Mapping

| Android Source | Size | Web / PWA Equivalent | Platform Notes |
| --- | --- | --- | --- |
| [SessionEngine.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/SessionEngine.kt) | 152 L | `sessionEngine.ts` using `performance.now()` | Pure logic; add missed-tick coalescing |
| [Routine.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/Routine.kt), [Store.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/Store.kt) | 345 L | `models.ts`, `store.ts`, `backup.ts` (`idb`) | Match exact JSON v1 backup format |
| [MeditationService.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/MeditationService.kt) | 468 L | Web Audio API + Wake Lock + Media Session | **iOS caveat:** locked-screen JS/audio is suspended |
| `Vibrator` | — | `navigator.vibrate()` | Android Chrome only; unsupported on iOS Safari |
| `Sensor.TYPE_ACCELEROMETER` | — | `DeviceMotionEvent` | Requires `requestPermission()` on iOS; foreground-only |
| `AudioFocusRequest` | — | Best-effort `audio.onpause` handling | No full browser equivalent |
| `ACTION_OPEN_DOCUMENT` / `CREATE_DOCUMENT` | — | `<input type="file">` + Blob download | Local background audio blobs stored in IndexedDB (quota-limited on iOS) |
| [SecureKeyStore.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/SecureKeyStore.kt) | 161 L | Client-side storage + explicit warning | No hardware keystore in browsers |
| [GeminiApiClient.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/GeminiApiClient.kt), [OpenAiApiClient.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/OpenAiApiClient.kt), [AiApiClient.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/AiApiClient.kt) | 946 L | `fetch()` over HTTPS | Verify CORS per provider endpoint |
| [ZenGardenView.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/ZenGardenView.kt), [GardenScreen.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/GardenScreen.kt) | 1,009 L | HTML5 `<canvas>` + Pointer Events | Multi-touch two-finger rake angle |
| [MainActivity.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/MainActivity.kt), [TimerScreen.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/TimerScreen.kt), [RoutineScreen.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/RoutineScreen.kt), [ChantScreen.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/ChantScreen.kt), [LogbookScreen.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/LogbookScreen.kt), [SettingsScreen.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/SettingsScreen.kt), [UiHelpers.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/UiHelpers.kt) | 2,274 L | React screens + SVG icons | Reuse 21 vector drawables as SVGs |

---

## 3. Data & Backup Compatibility Contract

To guarantee round-trip backups between the Android app and the PWA (per [data-and-backup.md](file:///C:/Users/koan/Repos/Meditation-Garden/specs/data-and-backup.md)):

- **JSON envelope:** `{"format": "Meditation Garden Android", "version": 1, "profiles": [], "logs": [], "chants": []}`.
- **Atomic restore:** Validate the entire payload before writing once; merge by stable UUID `id` (keep existing entries, skip incoming duplicates).
- **Routine validation ranges:** `name` (non-empty, ≤200 chars), `mode` (`0`–`2`: Duration / Open end / Until), `minutes` (`1`–`1200`, default `30`), `untilHour` (`0`–`23`, default `12`), `untilMinute` (`0`–`59`, default `0`), `delaySeconds` (`0`–`600`), `intervalMinutes` (`1`–`300`, default `5`), sound indices (`0`–`4`), counts (`0`–`10`: start `3`, end `1`, interval `0`), `volume` (`0`–`100`, default `80`), booleans (`vibration`, `sound` default `true`, `loop`, `shake`), `audio` URI (bytes not backed up).
- **First-run defaults:** `"Short meditation"` (`mode: 0`) and `"Free meditation"` (`mode: 1`).
- **Logs:** `id`, `name`, `start` (epoch ms, `> 0`), `duration` (ms, `> 0` and `≤ 604800000`), `completed`, `notes`; sorted descending by `start`; omit sessions `< 1000 ms`.
- **Chants:** `id`, `name`, `text` (UTF-8 `.txt` import/export).
- **Local-only state (not in JSON backup):** `sequence` (up to 20 duration-mode routines), interrupted-session checkpoint (`pendingName`, `pendingStart`, `pendingDuration`), Zen Garden canvas/history/rake settings, and local background audio blobs.

---

## 4. Phased Implementation Plan

### Phase 1 — Scaffold & PWA Baseline
- Initialize Vite + React + TypeScript + `vite-plugin-pwa` + Vitest.
- Copy the 5 `.wav` assets from [assets/](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/assets), convert app icons from [icon.png](file:///C:/Users/koan/Repos/Meditation-Garden/fastlane/metadata/android/en-US/images/icon.png) (`192×192`, `512×512`, maskable, Apple touch icon), and export the 21 Android vector drawables as SVGs.
- Configure Web App Manifest (`display: "standalone"`, theme colors, `start_url`, `scope`) and Workbox precaching for all `.wav` files and app shell.
- **Exit check:** Installable & launches offline on Android Chrome and iOS Safari.

### Phase 2 — Core Domain, Storage & Unit Tests
- Port [SessionEngine.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/SessionEngine.kt), [Routine.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/Routine.kt), and [Store.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/Store.kt) to `src/core/`.
- Implement IndexedDB persistence via `idb` (routines, sequence, chants, logs, checkpoint, settings, garden state, audio blobs) with first-run defaults.
- Implement JSON v1 backup export/import with full validation and UUID merge.
- Port [SessionEngineTest.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/test/java/at/koan/meditationgarden/SessionEngineTest.kt) to Vitest and add backup round-trip + validation tests.
- **Exit check:** Export from Android app imports cleanly into PWA and vice versa with zero data loss.

### Phase 3 — Audio & Session Runtime
- Build `audioEngine.ts` using Web Audio API (`AudioContext`, decoded `AudioBuffer` cache for all 5 `.wav` files, gain control, multi-strike bell scheduling, unlock on first user gesture).
- Wire platform adapters: Screen Wake Lock (re-acquired on `visibilitychange`), `MediaSession` metadata/controls, `navigator.vibrate()` (feature-detected), foreground `DeviceMotionEvent` shake-to-mokugyo (with iOS permission prompt).
- Support optional local background audio file upload stored as a Blob in IndexedDB.
- Persist session checkpoints periodically and recover interrupted sessions on relaunch.
- Show a concise, non-intrusive notice on iOS Safari advising users to keep the screen unlocked for reliable bell timing.
- **Exit check:** Accurate duration, open-end, and until-time sessions with bells, intervals, volume, and checkpoint recovery.

### Phase 4 — Core Feature Screens
- **Timer:** Active countdown/elapsed display, delay countdown, pause/stop, manual bell/mokugyo tap, sequence step progress.
- **Routines & Sequence Builder:** Full CRUD matching validation ranges, routine duplication/selection, and sequence builder (up to 20 duration-mode routines).
- **Chants:** List/editor, UTF-8 `.txt` import/export, BPM 10–180 mokugyo rhythm player.
- **Logbook:** Descending history, calendar filter, streaks/bar chart summary, manual entry creation, session notes editing, delete.
- **Settings:** JSON backup export/import, app version injected from `package.json`, storage persistence request (`navigator.storage.persist()`), and clear platform capability indicators.
- **Exit check:** Feature parity with native app across mobile and desktop viewports (safe-area insets handled for iOS notches/home indicator).

### Phase 5 — Zen Garden Canvas
- Port [ZenGardenView.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/ZenGardenView.kt) to HTML5 `<canvas>` (`devicePixelRatio`-scaled) with Pointer Events (`touch-action: none`).
- Implement Rake, Stone, and Grass tools, two-finger rake angle alignment, undo/redo history, reset, local IndexedDB persistence, and PNG/JPG export.
- **Exit check:** Smooth touch drawing on both Android Chrome and iOS Safari with preserved state after reload.

### Phase 6 — Optional BYOK AI Integrations
- Port [GeminiApiClient.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/GeminiApiClient.kt), [OpenAiApiClient.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/OpenAiApiClient.kt), and [AiApiClient.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/AiApiClient.kt) to `fetch()` clients and port [GeminiApiClientTest.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/test/java/at/koan/meditationgarden/GeminiApiClientTest.kt) and [OpenAiApiClientTest.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/test/java/at/koan/meditationgarden/OpenAiApiClientTest.kt) to Vitest.
- Verify browser **CORS** behavior for each target endpoint (add an optional configurable base URL / user-hosted proxy note if any endpoint blocks direct browser requests).
- Replace [SecureKeyStore.kt](file:///C:/Users/koan/Repos/Meditation-Garden/app/src/main/java/at/koan/meditationgarden/SecureKeyStore.kt) with an explicit UI warning that browser-stored API keys are accessible to origin scripts (offer session-only memory vs persistent storage choice).
- Keep the existing non-free-network transparency notice in Settings.
- **Exit check:** Optional AI features degrade cleanly offline or when unconfigured.

### Phase 7 — QA, Deployment & Future Native Wrapper
- Test on real **Android Chrome** and **iOS Safari** (installed to Home Screen): offline launch, audio unlock, Wake Lock, shake permission, Zen Garden multi-touch, safe-area insets, dark/light contrast, and Android ↔ PWA JSON backup round-trip.
- Deploy static build to GitHub Pages (with correct `base` path and HTTPS).
- **Optional follow-up:** If iOS locked-screen background audio/bells or haptics prove essential, wrap the same Vite build with **Capacitor** for a native iOS shell.

---

## 5. Key Risks & Mitigations

| Risk | Mitigation |
| --- | --- |
| **iOS suspends locked-screen PWAs** | Use Wake Lock + foreground guidance banner; rely on checkpoint recovery if killed; keep Capacitor as an escape hatch. |
| **Safari IndexedDB storage eviction** | Call `navigator.storage.persist()` and encourage periodic JSON backup export in Settings. |
| **No hardware keystore on web** | Do not mimic fake encryption security; warn clearly and offer session-only key mode. |
| **No `navigator.vibrate()` on iOS** | Feature-detect and hide or label vibration as unsupported on iOS Safari. |
| **AI endpoint CORS blocks** | Validate endpoints early in Phase 6; isolate API calls behind a clean adapter with clear error feedback. |
| **iOS Web Audio autoplay restrictions** | Unlock/resume `AudioContext` synchronously inside the Start button click handler. |

---

## 6. Definition of Done

- Installable offline-first PWA on Android Chrome and iOS Safari with all 5 `.wav` sounds precached.
- Full feature parity (Timer, Routines, Sequence, Chants + BPM mokugyo, Logbook, Zen Garden, Settings, optional BYOK AI).
- Lossless bidirectional JSON v1 backup compatibility with the Android app.
- Vitest suite passing for `sessionEngine`, backup validation/merge, and AI clients.

Would you like to place the PWA in a **new sibling repo** (e.g., `C:\Users\koan\Repos\Meditation-Garden-Web`) or a **`web/` subfolder**, and should we start **Phase 1**?