package at.koan.meditationhub

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaPlayer
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.json.JSONArray
import org.json.JSONException
import kotlin.math.abs

/** Device checks without a third-party test runner. Run with connectedDebugAndroidTest.  */
class SmokeInstrumentation : Instrumentation() {
    override fun onCreate(args: Bundle?) {
        super.onCreate(args)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            val c = getTargetContext()
            val launch = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val activity = startActivitySync(launch)
            waitForIdleSync()
            assertVisibleContent()
            for (tab in arrayOf<String>(
                "Routines",
                "Chants",
                "Zen Garden",
                "Logbook",
                "Settings",
                "Timer"
            )) {
                runOnMainSync(Runnable {
                    val button = find(activity.getWindow().getDecorView(), tab)
                    require(button != null, "Missing navigation: " + tab)
                    button!!.performClick()
                })
                waitForIdleSync()
            }
            runOnMainSync(Runnable { checkGarden(c) })
            for (sound in Routine.FILES) {
                val player = MediaPlayer()
                try {
                    c.getAssets().openFd(sound!!).use { asset ->
                        player.setDataSource(
                            asset.getFileDescriptor(),
                            asset.getStartOffset(),
                            asset.getLength()
                        )
                        player.prepare()
                        require(player.getDuration() > 0, "Empty audio: " + sound)
                    }
                } finally {
                    player.release()
                }
            }
            val store = Store(c)
            val before = store.backup()
            val count = store.logs().length()
            store.restore(before)
            require(before == store.backup(), "Restore should be idempotent")
            try {
                store.restore("{\"format\":\"wrong\"}")
                throw AssertionError("Invalid archive accepted")
            } catch (expected: JSONException) {
                require(before == store.backup(), "Invalid archive changed data")
            }
            val p = Routine()
            p.name = "Device smoke test"
            p.mode = 1
            p.sound = false
            p.startCount = 0
            p.endCount = 0
            val routines = JSONArray().put(p.json()).toString()
            runOnMainSync(Runnable {
                c.startForegroundService(
                    Intent(
                        c,
                        MeditationService::class.java
                    ).setAction(MeditationService.START).putExtra("profiles", routines)
                )
            })
            SystemClock.sleep(1300)
            runOnMainSync(Runnable {
                require(
                    MeditationService.current != null && MeditationService.current!!.active(),
                    "Service did not start"
                )
                c.startService(
                    Intent(
                        c,
                        MeditationService::class.java
                    ).setAction(MeditationService.PAUSE)
                )
            })
            waitForIdleSync()
            SystemClock.sleep(200)
            val paused = MeditationService.current!!.elapsed()
            SystemClock.sleep(1100)
            require(
                abs(MeditationService.current!!.elapsed() - paused) < 100,
                "Paused time was counted"
            )
            runOnMainSync(Runnable { activity.recreate() })
            waitForIdleSync()
            SystemClock.sleep(400)
            require(
                MeditationService.current != null && MeditationService.current!!.active(),
                "Activity recreation stopped the session"
            )
            runOnMainSync(Runnable {
                c.startService(
                    Intent(
                        c,
                        MeditationService::class.java
                    ).setAction(MeditationService.PAUSE)
                )
            })
            SystemClock.sleep(1200)
            runOnMainSync(Runnable {
                c.startService(
                    Intent(
                        c,
                        MeditationService::class.java
                    ).setAction(MeditationService.STOP)
                )
            })
            waitForIdleSync()
            SystemClock.sleep(400)
            require(
                store.logs().length() == count + 1,
                "Stopped session was not logged exactly once"
            )
            require(MeditationService.current == null, "Service did not release after stopping")
            // Remove the test's own entry without changing the rest of the app's data.
            val entries = store.logs()
            val keep = JSONArray()
            for (i in 0..<entries.length()) if ("Device smoke test" != entries.getJSONObject(i)
                    .optString("name")
            ) keep.put(entries.getJSONObject(i))
            store.saveLogs(keep)
            result.putString(
                "stream",
                "PASS: visible screen, navigation, five original audio files, atomic backup validation, pause/resume, Activity recreation, single logging, service cleanup\n"
            )
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAIL: " + Log.getStackTraceString(error))
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    /** Check the displayed surface too: a populated view tree can still render black. */
    private fun assertVisibleContent() {
        repeat(20) {
            val screenshot = uiAutomation.takeScreenshot()
            if (screenshot != null) {
                try {
                    val colors = HashSet<Int>()
                    // Exclude the status/navigation bars and sample the app's central area.
                    for (y in 2..17) for (x in 2..17) {
                        colors.add(screenshot.getPixel(
                            screenshot.width * x / 20, screenshot.height * y / 20
                        ) and 0x00ffffff)
                    }
                    // The light system splash can also contain many colors. Require the
                    // app's dark, non-black background before accepting the frame.
                    val hasAppBackground = colors.any { color ->
                        val red = (color shr 16) and 255
                        val green = (color shr 8) and 255
                        val blue = color and 255
                        red in 10..80 && green in 10..80 && blue in 10..80
                    }
                    if (colors.size > 8 && hasAppBackground) return
                } finally {
                    screenshot.recycle()
                }
            }
            SystemClock.sleep(250)
        }
        throw AssertionError("The app surface is blank despite its view hierarchy; check emulator graphics.")
    }

    private fun checkGarden(c: Context) {
        val prefs = c.getSharedPreferences("zen_garden", Context.MODE_PRIVATE)
        val before = prefs.getAll()
        try {
            val garden = ZenGardenView(c)
            garden.layout(0, 0, 600, 800)
            garden.clear()
            for (tool in arrayOf<String>("Rake", "Stone", "Grass")) {
                garden.setTool(tool)
                val now = SystemClock.uptimeMillis()
                val types = intArrayOf(
                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_UP
                )
                val xs = floatArrayOf(100f, 200f, 250f, 100f)
                val ys = floatArrayOf(100f, 100f, 250f, 100f)
                for (i in types.indices) {
                    val event = MotionEvent.obtain(now, now + i * 20, types[i], xs[i], ys[i], 0)
                    garden.onTouchEvent(event)
                    event.recycle()
                }
            }
            val image = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
            garden.draw(Canvas(image))
            image.recycle()
            require(garden.canUndo(), "Garden gestures were not recorded")
            garden.undo()
            require(garden.canRedo(), "Garden undo failed")
            garden.redo()
            garden.configure(12, 7, 0, 7)
            val restored = ZenGardenView(c)
            require(
                restored.canUndo() && restored.teeth == 12 && restored.spacing == 7 &&
                    restored.angle == 0 && restored.strength == 7,
                "Garden did not survive view recreation"
            )
            restored.undo()
            restored.undo()
            restored.undo()
            require(
                !restored.canUndo() && restored.canRedo(),
                "Garden history does not contain three gestures"
            )
            restored.clear()
            require(!restored.canUndo() && !restored.canRedo(), "New garden retained history")
            restored.layout(0, 0, 600, 800)
            restored.setTool("Rake")
            touch(restored, MotionEvent.ACTION_DOWN, intArrayOf(7), floatArrayOf(100f, 100f))
            touch(
                restored,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                intArrayOf(7, 12),
                floatArrayOf(100f, 100f, 200f, 100f)
            )
            // Reorder pointer indices: IDs must still identify the drawing finger.
            touch(
                restored,
                MotionEvent.ACTION_MOVE,
                intArrayOf(12, 7),
                floatArrayOf(100f, 200f, 100f, 100f)
            )
            touch(
                restored,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                intArrayOf(12, 7),
                floatArrayOf(100f, 200f, 100f, 100f)
            )
            touch(restored, MotionEvent.ACTION_MOVE, intArrayOf(12), floatArrayOf(220f, 310f))
            touch(restored, MotionEvent.ACTION_UP, intArrayOf(12), floatArrayOf(220f, 310f))
            try {
                val stroke = JSONArray(prefs.getString("drawing", "[]")).getJSONObject(0)
                val points = stroke.getJSONArray("points")
                val dirs = stroke.getJSONArray("directions")
                require(
                    points.length() == 6 && dirs.length() == 3,
                    "Two-finger alignment should move only the rake preview"
                )
                require(
                    abs(dirs.getDouble(0)) < .001 &&
                        abs(dirs.getDouble(1) - Math.PI / 2) < .001 &&
                        dirs.getDouble(1) == dirs.getDouble(2),
                    "One-finger drawing did not retain the two-finger alignment"
                )
                require(
                    stroke.getJSONArray("breaks").getBoolean(1),
                    "Primary finger handoff joined distant positions"
                )
                require(
                    points.getInt(2) == Math.round(
                        (220f + 80f * c.resources.displayMetrics.density) * 1000 / 600
                    ) && points.getInt(3) == Math.round(310f * 1000 / 800),
                    "One-finger drawing did not follow the handed-off pointer"
                )
            } catch (error: JSONException) {
                throw AssertionError(error)
            }
            restored.undo()
            require(
                !restored.canUndo() && restored.canRedo(),
                "Two-finger stroke was not one undo action"
            )
            restored.redo()
        } finally {
            val editor = prefs.edit().clear()
            for (entry in before.entries) {
                val value: Any? = entry.value
                if (value is String) editor.putString(entry.key, value)
                else if (value is Int) editor.putInt(entry.key, value)
            }
            editor.commit()
        }
    }

    private fun touch(garden: ZenGardenView, action: Int, ids: IntArray, xy: FloatArray) {
        val properties = arrayOfNulls<PointerProperties>(ids.size)
        val coordinates = arrayOfNulls<PointerCoords>(ids.size)
        for (i in ids.indices) {
            properties[i] = PointerProperties()
            properties[i]!!.id = ids[i]
            properties[i]!!.toolType = MotionEvent.TOOL_TYPE_FINGER
            coordinates[i] = PointerCoords()
            coordinates[i]!!.x = xy[i * 2]
            coordinates[i]!!.y = xy[i * 2 + 1]
            coordinates[i]!!.pressure = 1f
            coordinates[i]!!.size = 1f
        }
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(
            now, now, action, ids.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0
        )
        require(garden.onTouchEvent(event), "Garden rejected touch event")
        event.recycle()
    }

    private fun find(view: View, text: String?): View? {
        if (view is Button && view.getText().toString() == text) return view
        if (view is ViewGroup) for (i in 0..<view.getChildCount()) {
            val child = find(view.getChildAt(i), text)
            if (child != null) return child
        }
        return null
    }

    companion object {
        private fun require(condition: Boolean, message: String?) {
            if (!condition) throw AssertionError(message)
        }
    }
}
