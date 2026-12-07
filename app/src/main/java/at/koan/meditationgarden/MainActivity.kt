package at.koan.meditationgarden

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Objects
import java.util.UUID

class MainActivity : Activity() {
    internal val handler = Handler(Looper.getMainLooper())
    internal lateinit var store: Store
    internal lateinit var sequenceAddon: SequenceAddon
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    internal lateinit var ui: UiHelpers
    internal var timer: TextView? = null
    internal var status: TextView? = null
    internal var progressBar: ProgressBar? = null
    internal var pause: Button? = null
    internal var stop: Button? = null
    internal var routinesCard: LinearLayout? = null
    internal var routineSpinner: Spinner? = null
    internal var gardenView: ZenGardenView? = null
    private val gardenVolumeKeys = mutableSetOf<Int>()
    private var page: String? = "Timer"
    internal var exportChant: String? = ""
    private var pendingStart: String? = null
    internal var editing: Routine? = null
    private var preview: MediaPlayer? = null
    internal var chanting = false
    internal var chantTempo = 60
    private var lastSessionActive = false

    private val refresh: Runnable = object : Runnable {
        override fun run() {
            val s = MeditationService.current
            val sessionActive = s?.active() == true
            if (lastSessionActive && !sessionActive) {
                checkAndPromptRating()
            }
            lastSessionActive = sessionActive
            if (timer != null) {
                val s = MeditationService.current
                timer!!.text = if (s == null) "-00:00" else "-" + MeditationService.format(s.displayedTime())
                status!!.text = if (s == null) "Inactive" else s.status()
                if (progressBar != null) {
                    if (s?.isFinishing() == true) {
                        progressBar!!.isIndeterminate = true
                    } else if (s == null || !s.active()) {
                        progressBar!!.isIndeterminate = false
                        progressBar!!.progress = 0
                    } else if (s.delayRemaining() > 0) {
                        progressBar!!.isIndeterminate = true
                    } else {
                        val p = s.routine()
                        if (p != null && p.mode == 0 && p.minutes > 0) {
                            progressBar!!.isIndeterminate = false
                            val total = p.minutes * 60000L
                            val el = s.elapsed()
                            val prog = ((el.toDouble() / total.toDouble()) * 1000).toInt()
                            progressBar!!.progress = Math.max(0, Math.min(1000, prog))
                        } else if (p != null && p.mode == 1) {
                            progressBar!!.isIndeterminate = false
                            val sweep = 60 * 60 * 1000L
                            val phase = s.elapsed() % (2 * sweep)
                            val position = if (phase <= sweep) phase else 2 * sweep - phase
                            progressBar!!.progress = (position * 1000 / sweep).toInt()
                        } else if (p != null && p.mode == 2) {
                            progressBar!!.isIndeterminate = false
                            val el = s.elapsed()
                            val rem = s.displayedTime()
                            val total = el + rem
                            if (total > 0) {
                                val prog = ((el.toDouble() / total.toDouble()) * 1000).toInt()
                                progressBar!!.progress = Math.max(0, Math.min(1000, prog))
                            } else {
                                progressBar!!.progress = 0
                            }
                        } else {
                            progressBar!!.isIndeterminate = true
                        }
                    }
                }
                routinesCard?.visibility = if (s == null) View.VISIBLE else View.GONE
                val sessionActive = s?.active() == true
                pause!!.isEnabled = true
                stop!!.isEnabled = sessionActive
                pause!!.alpha = 1f
                stop!!.alpha = if (sessionActive) 1f else 0.5f
                val pauseLabel = if (!sessionActive) "Start" else if (s.state() == SessionEngine.State.PAUSED) "Resume" else "Pause"
                if (pause!!.text != pauseLabel) {
                    pause!!.text = pauseLabel
                    setButtonIcon(pause!!, if (pauseLabel == "Pause") R.drawable.ic_pause else R.drawable.ic_play)
                }
            }
            handler.postDelayed(this, 400)
        }
    }

    internal val beat: Runnable = object : Runnable {
        override fun run() {
            if (!chanting) return
            preview(3)
            handler.postDelayed(this, (60000 / chantTempo).toLong())
        }
    }

    public override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        android.util.Log.d("Meditation Garden", "onCreate called")
        store = Store(this)
        ui = UiHelpers(this)
        sequenceAddon = SequenceAddon(this)
        if (MeditationService.current == null) store.recover()
        if (state != null) {
            page = state.getString("page", "Timer")
            exportChant = state.getString("exportChant", "")
            pendingStart = state.getString("pendingStart")
            try {
                val editJson = state.getString("editing")
                if (editJson != null) editing = Routine.from(JSONObject(editJson))
            } catch (ignored: JSONException) {
                editing = null
            }
        }
        show(page!!)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("page", page)
        out.putString("exportChant", exportChant)
        out.putString("pendingStart", pendingStart)
        if (editing != null) out.putString("editing", editing!!.json().toString())
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
        sequenceAddon.refresh()
        checkAndPromptRating()
    }

    internal fun checkAndPromptRating() {
        if (!store.isRatingPrompted() && store.shouldPromptRating()) {
            AlertDialog.Builder(this)
                .setTitle("Enjoying Meditation Garden?")
                .setMessage("If the Meditation Garden app is useful, please consider a 5-star rating on the Google Play Store. Your support helps me to continue development and others to discover the app.")
                .setPositiveButton("Rate 5 Stars") { _, _ ->
                    store.setRatingPrompted(true)
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")))
                    } catch (_: ActivityNotFoundException) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName")))
                    }
                }
                .setNeutralButton("Later", null)
                .setNegativeButton("No, thanks") { _, _ ->
                    store.setRatingPrompted(true)
                }
                .show()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresh)
        chanting = false
        handler.removeCallbacks(beat)
        if (preview != null) {
            preview!!.release()
            preview = null
        }
    }

    override fun onDestroy() {
        sequenceAddon.close()
        super.onDestroy()
    }

    internal fun dp(n: Int): Int {
        return Math.round(n * resources.displayMetrics.density)
    }

    internal fun panel(color: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(18).toFloat()
        return d
    }

    internal fun text(value: String?, size: Int, color: Int): TextView {
        val t = TextView(this)
        t.text = value
        t.setTextColor(color)
        t.textSize = size.toFloat()
        t.setPadding(0, dp(7), 0, dp(7))
        return t
    }

    internal fun button(value: String?, action: Runnable): Button {
        val b = Button(this)
        b.text = value
        b.setTextColor(INK)
        b.isAllCaps = false
        b.background = panel(0xff2d443a.toInt())
        b.setOnClickListener { action.run() }
        b.minHeight = dp(48)
        return b
    }

    internal fun setButtonIcon(button: Button, iconRes: Int) {
        val icon = getDrawable(iconRes)!!.mutate()
        icon.setTintList(button.textColors)
        icon.setBounds(0, 0, dp(24), dp(24))
        button.setCompoundDrawablesRelative(icon, null, null, null)
        button.compoundDrawablePadding = dp(8)
        button.setPaddingRelative(dp(16), button.paddingTop, dp(16), button.paddingBottom)
    }

    private fun setNavButtonIcon(button: Button, iconRes: Int) {
        val icon = getDrawable(iconRes)!!.mutate()
        icon.setTintList(button.textColors)
        icon.setBounds(0, 0, dp(20), dp(20))
        button.setCompoundDrawablesRelative(null, icon, null, null)
        button.compoundDrawablePadding = dp(2)
        button.setPadding(dp(2), dp(4), dp(2), dp(4))
        button.textSize = 11f
        button.isSingleLine = true
    }

    @Suppress("deprecation")
    internal fun show(name: String) {
        android.util.Log.d("Meditation Garden", "show called: $name")
        page = name
        timer = null
        status = null
        routinesCard = null
        routineSpinner = null
        gardenView = null
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        if (Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            if (v.paddingLeft != bars.left || v.paddingTop != bars.top ||
                v.paddingRight != bars.right || v.paddingBottom != bars.bottom) {
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            }
            insets
        }
        if (Build.VERSION.SDK_INT < 30) {
            root.setOnApplyWindowInsetsListener { v, i ->
                val l = i.systemWindowInsetLeft
                val t = i.systemWindowInsetTop
                val r = i.systemWindowInsetRight
                val b = i.systemWindowInsetBottom
                if (v.paddingLeft != l || v.paddingTop != t || v.paddingRight != r || v.paddingBottom != b) {
                    v.setPadding(l, t, r, b)
                }
                i
            }
        }
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(12), dp(8), dp(12), dp(8))

        val brand = text("Meditation Garden", 20, ACCENT)
        brand.setTypeface(null, Typeface.BOLD)
        val brandParams = LinearLayout.LayoutParams(0, -2, 1f)
        header.addView(brand, brandParams)

        val settingsBtn = button("Settings", Runnable { show("Settings") })
        if (name == "Settings") {
            settingsBtn.setTextColor(ACCENT)
            settingsBtn.background = panel(CARD)
        } else {
            settingsBtn.setTextColor(MUTED)
            settingsBtn.background = null
        }
        settingsBtn.setPadding(dp(10), dp(4), dp(10), dp(4))
        settingsBtn.minHeight = 0
        settingsBtn.minimumHeight = 0
        setButtonIcon(settingsBtn, R.drawable.ic_settings)
        header.addView(settingsBtn)
        root.addView(header)

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(20), dp(10), dp(20), dp(30))
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.setPadding(dp(2), dp(4), dp(2), dp(4))

        val tabs = arrayOf("Timer", "Routines", "Chants", "Logbook", "Garden")
        val icons = intArrayOf(
            R.drawable.ic_meditation,
            R.drawable.ic_tune,
            R.drawable.ic_read,
            R.drawable.ic_sequence,
            R.drawable.ic_edit
        )

        for (i in tabs.indices) {
            val tab = tabs[i]
            val b = button(tab, Runnable { show(tab) })
            setNavButtonIcon(b, icons[i])
            if (tab == name) {
                b.setTextColor(BG)
                b.background = panel(ACCENT)
            } else {
                b.setTextColor(MUTED)
                b.background = panel(CARD)
            }
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(dp(1), dp(2), dp(1), dp(2))
            nav.addView(b, lp)
        }
        root.addView(nav)
        setContentView(root)
        root.requestApplyInsets()
        try {
            when (name) {
                "Garden" -> GardenScreen(this, ui, store, content).show()
                "Routines" -> RoutineScreen(this, ui, store, sequenceAddon, content).show()
                "Chants" -> ChantScreen(this, ui, store, content).show()
                "Logbook" -> LogbookScreen(this, ui, store, content).show()
                "Settings" -> SettingsScreen(this, ui, store, content).show()
                else -> TimerScreen(this, ui, store, content).show()
            }
        } catch (e: Exception) {
            android.util.Log.e("Meditation Garden", "Error rendering $name", e)
            message("Could not open data", e.message)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val rotation = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            else -> 0
        }
        if (rotation != 0 && gardenView?.rotateRake(rotation) == true) {
            gardenVolumeKeys.add(keyCode)
            return true
        }
        if (keyCode in gardenVolumeKeys) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (gardenVolumeKeys.remove(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    internal fun triggerSound(sound: Int) {
        if (sound in Routine.FILES.indices) preview(sound)
        else preview(sound)
    }

    internal fun sequence() {
        RoutineScreen(this, ui, store, sequenceAddon, content).sequence()
    }

    internal fun start(routines: List<Routine>) {
        if (MeditationService.current != null) {
            toast("End the current session before starting another.")
            show("Timer")
            return
        }
        val a = JSONArray()
        for (p in routines) a.put(p.json())
        pendingStart = a.toString()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(
            arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFY
        )
        else launch()
    }

    private fun launch() {
        if (pendingStart == null) return
        startForegroundService(
            Intent(this, MeditationService::class.java).setAction(
                MeditationService.START
            ).putExtra("profiles", pendingStart)
        )
        pendingStart = null
        show("Timer")
    }

    override fun onRequestPermissionsResult(
        request: Int,
        permissions: Array<out String>,
        results: IntArray
    ) {
        super.onRequestPermissionsResult(request, permissions, results)
        if (request == NOTIFY) {
            if (results.isEmpty() || results[0] != PackageManager.PERMISSION_GRANTED) toast("Notifications are off. Use the app to pause or stop.")
            launch()
        }
    }

    internal fun control(action: String?) {
        if (MeditationService.current != null) startService(
            Intent(
                this,
                MeditationService::class.java
            ).setAction(action)
        )
    }

    internal fun preview(sound: Int) {
        try {
            if (preview != null) preview!!.release()
            preview = MediaPlayer()
            assets.openFd(Routine.FILES[sound]).use { a ->
                preview!!.setDataSource(a.fileDescriptor, a.startOffset, a.length)
            }
            preview!!.setOnCompletionListener { p: MediaPlayer? ->
                p!!.release()
                if (preview === p) preview = null
            }
            preview!!.prepare()
            preview!!.start()
        } catch (e: Exception) {
            toast("Cannot play sound: " + e.message)
        }
    }

    internal fun without(all: JSONArray, id: String?): JSONArray {
        val result = JSONArray()
        for (i in 0..<all.length()) if (all.getJSONObject(i)
                .getString("id") != id
        ) result.put(all.getJSONObject(i))
        return result
    }

    internal fun remove(kind: String, id: String?) {
        try {
            if (kind == "log") store.saveLogs(
                without(
                    store.logs(),
                    id
                )
            ) else store.saveChants(without(store.chants(), id))
        } catch (e: Exception) {
            toast(e.message)
        }
    }

    internal fun createDocument(request: Int, mime: String?, name: String?) {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime)
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, name),
                request
            )
        } catch (e: ActivityNotFoundException) {
            toast("No document provider is available on this device.")
        }
    }

    internal fun openDocument(request: Int, mime: String?) {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),
                request
            )
        } catch (e: ActivityNotFoundException) {
            toast("No document provider is available on this device.")
        }
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (result != RESULT_OK || data == null || data.data == null) {
            if (request == RoutineScreen.AUDIO && editing != null) RoutineScreen(this, ui, store, sequenceAddon, content).editRoutine(
                editing!!,
                !hasRoutine(editing!!.id)
            )
            return
        }
        val uri = data.data
        try {
            if (request == RoutineScreen.AUDIO) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri!!,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: SecurityException) {
                    toast("This provider cannot keep access to audio. Choose a local file if playback later fails.")
                }
                if (editing != null) {
                    editing!!.audio = uri.toString()
                    RoutineScreen(this, ui, store, sequenceAddon, content).editRoutine(editing!!, !hasRoutine(editing!!.id))
                }
            } else if (request == SettingsScreen.EXPORT || request == ChantScreen.CHANT_EXPORT) {
                val value =
                    (if (request == SettingsScreen.EXPORT) store.backup() else exportChant)!!
                contentResolver.openOutputStream(uri!!, "wt").use { output ->
                    if (output == null) throw IOException("Cannot open destination")
                    output.write(value.toByteArray(StandardCharsets.UTF_8))
                }
                toast("Export saved.")
            } else if (request == SettingsScreen.IMPORT) {
                if (MeditationService.current != null) throw IOException("End the session before restoring.")
                store.restore(readText(uri!!, 5 * 1024 * 1024))
                toast("Backup restored.")
                show(page!!)
            } else if (request == ChantScreen.CHANT_IMPORT) {
                val chant = JSONObject().put("id", UUID.randomUUID().toString())
                    .put("name", "Imported chant").put("text", readText(uri!!, 1024 * 1024))
                ChantScreen(this, ui, store, content).editChant(chant)
            } else if (request == GardenScreen.GARDEN_EXPORT || request == GardenScreen.GARDEN_EXPORT_JPG) {
                val file = java.io.File(filesDir, "zen_garden_ai.png")
                if (file.exists()) {
                    val exportUri = uri!!
                    val asJpg = request == GardenScreen.GARDEN_EXPORT_JPG
                    Thread {
                        try {
                            contentResolver.openOutputStream(exportUri)?.use { output ->
                                java.io.FileInputStream(file).use { input ->
                                    if (asJpg) {
                                        val bitmap = android.graphics.BitmapFactory.decodeStream(input)
                                        bitmap?.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, output)
                                    } else {
                                        input.copyTo(output)
                                    }
                                }
                            }
                            val format = if (asJpg) "JPG" else "PNG"
                            runOnUiThread { toast("3D Zen Garden exported as $format.") }
                        } catch (e: Exception) {
                            runOnUiThread { message("Could not complete this action", e.message) }
                        }
                    }.start()
                } else {
                    toast("No 3D image to export.")
                }
            }
        } catch (e: Exception) {
            message("Could not complete this action", e.message)
        }
    }

    private fun hasRoutine(id: String?): Boolean {
        for (p in store.routines()) if (p.id == id) return true
        return false
    }

    @kotlin.Throws(IOException::class)
    private fun readText(uri: Uri, limit: Int): String {
        contentResolver.openInputStream(uri).use { `in` ->
            ByteArrayOutputStream().use { out ->
                if (`in` == null) throw IOException("Cannot read file")
                val buffer = ByteArray(8192)
                var n: Int
                while ((`in`.read(buffer).also { n = it }) != -1) {
                    if (out.size() + n > limit) throw IOException("File is too large")
                    out.write(buffer, 0, n)
                }
                return out.toString("UTF-8").replaceFirst("^\\uFEFF".toRegex(), "")
            }
        }
    }

    internal fun getAudioFileName(uriString: String): String {
        if (uriString.trim().isEmpty()) return "No background audio selected"
        try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "content") {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1) {
                            val name = cursor.getString(nameIndex)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
            }
            val lastSegment = uri.lastPathSegment
            if (!lastSegment.isNullOrBlank()) {
                return lastSegment.substringAfterLast('/')
            }
        } catch (ignored: Exception) {
        }
        return "Background audio selected"
    }

    internal fun safeName(name: String): String {
        return name.replace("[^a-zA-Z0-9 _-]".toRegex(), "_")
    }

    internal fun message(title: String?, detail: String?) {
        AlertDialog.Builder(this).setTitle(title).setMessage(detail).setPositiveButton("OK", null)
            .show()
    }

    internal fun toast(value: String?) {
        Toast.makeText(
            this,
            Objects.requireNonNullElse<String?>(value, "Action failed"),
            Toast.LENGTH_LONG
        ).show()
    }

    companion object {
        private val BG = 0xff121e1a.toInt()
        private val CARD = 0xff1e2e27.toInt()
        private val INK = 0xfff0f7f4.toInt()
        private val MUTED = 0xffb0c4bc.toInt()
        private val ACCENT = 0xff82ce9f.toInt()
        private const val NOTIFY = 15
    }
}
