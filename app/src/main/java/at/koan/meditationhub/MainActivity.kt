package at.koan.meditationhub

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.DatePickerDialog.OnDateSetListener
import android.app.TimePickerDialog
import android.app.TimePickerDialog.OnTimeSetListener
import android.content.ActivityNotFoundException
import android.content.DialogInterface
import android.content.DialogInterface.OnShowListener
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.MediaPlayer.OnCompletionListener
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.View.OnApplyWindowInsetsListener
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.AdapterView.OnItemSelectedListener
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.DatePicker
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.TimePicker
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Objects
import java.util.UUID

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private lateinit var sequenceAddon: SequenceAddon
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private var timer: TextView? = null
    private var status: TextView? = null
    private var progressBar: ProgressBar? = null
    private var pause: Button? = null
    private var stop: Button? = null
    private var routinesCard: LinearLayout? = null
    private var routineSpinner: Spinner? = null
    private var gardenView: ZenGardenView? = null
    private val gardenVolumeKeys = mutableSetOf<Int>()
    private var page: String? = "Timer"
    private var exportChant: String? = ""
    private var pendingStart: String? = null
    private var editing: Routine? = null
    private var preview: MediaPlayer? = null
    private var chanting = false
    private var chantTempo = 60
    private val refresh: Runnable = object : Runnable {
        override fun run() {
            if (timer != null) {
                val s = MeditationService.current
                timer!!.setText(if (s == null) "-00:00" else "-" + MeditationService.format(s.displayedTime()))
                status!!.setText(if (s == null) "Inactive" else s.status())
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
    private val beat: Runnable = object : Runnable {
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

    private fun dp(n: Int): Int {
        return Math.round(n * getResources().getDisplayMetrics().density)
    }

    private fun panel(color: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.setCornerRadius(dp(18).toFloat())
        return d
    }

    private fun text(value: String?, size: Int, color: Int): TextView {
        val t = TextView(this)
        t.setText(value)
        t.setTextColor(color)
        t.setTextSize(size.toFloat())
        t.setPadding(0, dp(7), 0, dp(7))
        return t
    }

    private fun title(value: String?) {
        val t = text(value, 27, INK)
        t.setTypeface(null, Typeface.BOLD)
        content.addView(t)
    }

    private fun note(value: String?) {
        content.addView(text(value, 15, MUTED))
    }

    private fun button(value: String?, action: Runnable): Button {
        val b = Button(this)
        b.setText(value)
        b.setTextColor(INK)
        b.setAllCaps(false)
        b.setBackground(panel(0xff2d443a.toInt()))
        b.setOnClickListener(View.OnClickListener { action.run() })
        b.setMinHeight(dp(48))
        return b
    }

    private fun setButtonIcon(button: Button, iconRes: Int) {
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

    private fun command(value: String?, action: Runnable): Button {
        val b = button(value, action)
        val params = LinearLayout.LayoutParams(-1, -2)
        params.setMargins(0, dp(6), 0, dp(6))
        content.addView(b, params)
        return b
    }

    private fun card(): LinearLayout {
        val box = LinearLayout(this)
        box.setOrientation(LinearLayout.VERTICAL)
        box.setPadding(dp(16), dp(10), dp(16), dp(10))
        box.setBackground(panel(CARD))
        val params = LinearLayout.LayoutParams(-1, -2)
        params.setMargins(0, dp(8), 0, dp(8))
        content.addView(box, params)
        return box
    }

    @Suppress("deprecation")
    private fun show(name: String) {
        android.util.Log.d("Meditation Garden", "show called: $name")
        page = name
        timer = null
        status = null
        routinesCard = null
        routineSpinner = null
        gardenView = null
        root = LinearLayout(this)
        root.setOrientation(LinearLayout.VERTICAL)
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
            settingsBtn.setBackground(panel(CARD))
        } else {
            settingsBtn.setTextColor(MUTED)
            settingsBtn.setBackground(null)
        }
        settingsBtn.setPadding(dp(10), dp(4), dp(10), dp(4))
        settingsBtn.setMinHeight(0)
        settingsBtn.setMinimumHeight(0)
        setButtonIcon(settingsBtn, R.drawable.ic_settings)
        header.addView(settingsBtn)
        root.addView(header)

        val scroll = ScrollView(this)
        scroll.setFillViewport(true)
        content = LinearLayout(this)
        content.setOrientation(LinearLayout.VERTICAL)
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
                b.setBackground(panel(ACCENT))
            } else {
                b.setTextColor(MUTED)
                b.setBackground(panel(CARD))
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
                "Garden" -> zenGarden()
                "Routines" -> routines()
                "Chants" -> chants()
                "Logbook" -> logs()
                "Settings" -> backup()
                else -> timer()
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

    private fun zenGarden() {
        //title("Little Zen Garden")
        val zenHintText = "Drag slowly to rake your little Zen Garden, outline a stone, or plant grass. While raking, use Volume Up/Down to turn the rake, or align it with two fingers. Your garden saves automatically."
        val aiHintText = "You can manipulate the image by adding your change request and hitting the \"AI\" button. If the image fits, press the \"back\" button to return to 2D mode. The image is saved unless you change the 2D picture."
        val zenHint = text(zenHintText, 15, MUTED)
        content.addView(zenHint)
        val garden = ZenGardenView(this)
        gardenView = garden
        val toolRow = LinearLayout(this)
        toolRow.orientation = LinearLayout.HORIZONTAL
        toolRow.gravity = Gravity.CENTER_VERTICAL
        val tool = select(toolRow, "Garden Object:", arrayOf<String>("Rake", "Stone", "Grass"), 0)
        val toolParams = LinearLayout.LayoutParams(0, -2, 1f)
        toolParams.marginStart = dp(12)
        tool.layoutParams = toolParams
        content.addView(toolRow, LinearLayout.LayoutParams(-1, -2))
        tool.setOnItemSelectedListener(object : OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                garden.setTool(arrayOf<String>("Rake", "Stone", "Grass")[position])
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        })
        val tools = LinearLayout(this)
        val undo = button("Undo", Runnable { garden.undo() })
        val undoParams = LinearLayout.LayoutParams(0, -2, 1f)
        undoParams.setMargins(0, 0, dp(4), 0)
        tools.addView(undo, undoParams)

        val redo = button("Redo", Runnable { garden.redo() })
        val redoParams = LinearLayout.LayoutParams(0, -2, 1f)
        redoParams.setMargins(dp(4), 0, dp(4), 0)
        tools.addView(redo, redoParams)

        val newBtn = button("New", Runnable {
            AlertDialog.Builder(this).setTitle("Start with a new Zen Garden?")
                .setMessage("This removes the stones and grass and smooths out the sand leaving an even surface.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(
                    "Clear",
                    DialogInterface.OnClickListener { d: DialogInterface?, w: Int -> garden.clear() })
                .show()
        })
        val newParams = LinearLayout.LayoutParams(0, -2, 1f)
        newParams.setMargins(dp(4), 0, dp(4), 0)
        tools.addView(newBtn, newParams)
        garden.setOnChanged(Runnable {
            undo.setEnabled(garden.canUndo())
            redo.setEnabled(garden.canRedo())
            java.io.File(filesDir, "zen_garden_ai.png").delete()
        })
        undo.setEnabled(garden.canUndo())
        redo.setEnabled(garden.canRedo())
        content.addView(tools)
        val rakeOptions = button("Options", Runnable {
            val b = form()
            val teeth = slider(b, "Teeth", 1, 20, garden.teeth)
            val spacing = slider(b, "Tooth spacing", 2, 15, garden.spacing)
            val angle = slider(b, "Rake angle (degrees)", 0, 180, garden.angle)
            val strength = slider(b, "Strength (higher is darker)", 1, 10, garden.strength)
            val dialog = AlertDialog.Builder(this).setTitle("Rake options").setView(scroll(b))
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
            dialog.setOnShowListener(OnShowListener { d: DialogInterface? ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                    View.OnClickListener { v: View? ->
                        try {
                            garden.configure(
                                teeth.progress,
                                spacing.progress,
                                angle.progress,
                                strength.progress
                            )
                            dialog.dismiss()
                        } catch (e: Exception) {
                            toast(e.message)
                        }
                    })
            })
            dialog.show()
        })
        val rakeParams = LinearLayout.LayoutParams(0, -2, 1f)
        rakeParams.setMargins(dp(4), 0, dp(4), 0)
        tools.addView(rakeOptions, rakeParams)

        val ai3dBtn = button("3D", Runnable {})
        val ai3dParams = LinearLayout.LayoutParams(0, -2, 1f)
        ai3dParams.setMargins(dp(4), 0, 0, 0)
        tools.addView(ai3dBtn, ai3dParams)

        for ((actionButton, iconRes) in listOf(
            undo to R.drawable.ic_undo,
            redo to R.drawable.ic_redo,
            newBtn to R.drawable.ic_add,
            rakeOptions to R.drawable.ic_tune,
            ai3dBtn to R.drawable.ic_ai
        )) {
            val icon = getDrawable(iconRes)!!.mutate()
            icon.setTintList(actionButton.textColors)
            icon.setBounds(0, 0, dp(24), dp(24))
            actionButton.contentDescription = if (actionButton === ai3dBtn) "Generate AI garden" else actionButton.text
            actionButton.tooltipText = actionButton.contentDescription
            actionButton.text = ""
            actionButton.textSize = 0f
            actionButton.includeFontPadding = false
            actionButton.gravity = Gravity.CENTER
            actionButton.setCompoundDrawablesRelative(null, icon, null, null)
            actionButton.compoundDrawablePadding = 0
            actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
        }

        var currentAiImage: Bitmap? = null
        val savedAiImageFile = java.io.File(filesDir, "zen_garden_ai.png")
        val gardenContainer = FrameLayout(this)
        val gardenParams = LinearLayout.LayoutParams(-1, dp(480))
        gardenParams.topMargin = dp(12)

        val imageView3d = ImageView(this)
        imageView3d.scaleType = ImageView.ScaleType.FIT_CENTER
        imageView3d.visibility = View.GONE

        val imageControls = LinearLayout(this)
        imageControls.orientation = LinearLayout.HORIZONTAL
        imageControls.gravity = Gravity.CENTER_VERTICAL
        imageControls.visibility = View.GONE

        val backToCanvasBtn = button("Back to 2D", Runnable {
            imageView3d.visibility = View.GONE
            imageControls.visibility = View.GONE
            tools.visibility = View.VISIBLE
            garden.visibility = View.VISIBLE
            toolRow.visibility = View.VISIBLE
            zenHint.text = zenHintText
        })
        val imageBackParams = LinearLayout.LayoutParams(dp(60), -2)
        imageBackParams.setMargins(0, dp(8), dp(4), 0)
        imageControls.addView(backToCanvasBtn, imageBackParams)

        val promptInput = EditText(this)
        promptInput.hint = "Image change request>"
        promptInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        promptInput.setSingleLine(true)
        val promptParams = LinearLayout.LayoutParams(0, -2, 3f)
        promptParams.setMargins(dp(4), dp(8), dp(4), 0)
        imageControls.addView(promptInput, promptParams)

        val refineAiBtn = button("AI", Runnable {})
        val refineParams = LinearLayout.LayoutParams(dp(60), -2)
        refineParams.setMargins(dp(4), dp(8), 0, 0)
        imageControls.addView(refineAiBtn, refineParams)

        for ((actionButton, iconRes, description) in listOf(
            Triple(backToCanvasBtn, R.drawable.ic_arrow_back, "Back to 2D canvas"),
            Triple(refineAiBtn, R.drawable.ic_ai, "Refine AI image")
        )) {
            val icon = getDrawable(iconRes)!!.mutate()
            icon.setTintList(actionButton.textColors)
            icon.setBounds(0, 0, dp(24), dp(24))
            actionButton.contentDescription = description
            actionButton.tooltipText = description
            actionButton.text = ""
            actionButton.textSize = 0f
            actionButton.includeFontPadding = false
            actionButton.gravity = Gravity.CENTER
            actionButton.setCompoundDrawablesRelative(null, icon, null, null)
            actionButton.compoundDrawablePadding = 0
            actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
            actionButton.setMinWidth(0)
            actionButton.setMinimumWidth(0)
        }

        gardenContainer.addView(garden, FrameLayout.LayoutParams(-1, -1))
        gardenContainer.addView(imageView3d, FrameLayout.LayoutParams(-1, -1))

        val progressBar3d = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progressBar3d.max = 100
        progressBar3d.isIndeterminate = true
        progressBar3d.visibility = View.GONE
        val progressText3d = text("Generating image...", 12, MUTED)
        progressText3d.visibility = View.GONE

        val progressParams = LinearLayout.LayoutParams(-1, dp(4))
        progressParams.topMargin = dp(4)
        content.addView(progressBar3d, progressParams)
        content.addView(progressText3d, LinearLayout.LayoutParams(-1, -2))
        content.addView(gardenContainer, gardenParams)

        content.addView(imageControls, content.indexOfChild(tools))

        fun showAiImage(imageBitmap: Bitmap) {
            currentAiImage = imageBitmap
            try {
                FileOutputStream(savedAiImageFile).use { output ->
                    imageBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            } catch (_: IOException) {
                toast("Could not save the generated image.")
            }
            imageView3d.setImageBitmap(imageBitmap)
            imageView3d.setBackground(panel(CARD))
            garden.visibility = View.GONE
            toolRow.visibility = View.GONE
            zenHint.text = aiHintText
            imageView3d.visibility = View.VISIBLE
            tools.visibility = View.GONE
            imageControls.visibility = View.VISIBLE
        }

        fun loadSavedAiImage(): Bitmap? {
            if (!savedAiImageFile.exists()) return null
            return try {
                FileInputStream(savedAiImageFile).use { BitmapFactory.decodeStream(it) }
            } catch (_: IOException) {
                null
            }
        }

        fun requestAiImage(sourceBitmap: Bitmap, prompt: String, button: Button) {
            val secureStore = SecureKeyStore(this)
            val provider = secureStore.getSelectedProvider()
            val apiKey = secureStore.getActiveApiKey()
            val providerName = if (provider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini"
            if (apiKey == null) {
                toast("Set an $providerName API key in Settings first.")
                return
            }

            progressBar3d.visibility = View.VISIBLE
            progressText3d.visibility = View.VISIBLE
            progressText3d.text = "Generating image..."
            button.isEnabled = false
            button.alpha = 0.5f

            AiApiClient(provider).generate3dGarden(
                apiKey,
                sourceBitmap,
                "Create a beautiful 3D zen garden view based on the layout of the attached image. $prompt",
                object : AiApiClient.ImageCallback {
                    override fun onProgress(percent: Int) {
                        handler.post {
                            progressBar3d.isIndeterminate = false
                            progressBar3d.progress = percent.coerceIn(0, 100)
                            progressText3d.text = "Generating image... $percent% (estimated)"
                        }
                    }

                    override fun onSuccess(imageBitmap: Bitmap) {
                        handler.post {
                            progressBar3d.visibility = View.GONE
                            progressText3d.visibility = View.GONE
                            button.isEnabled = true
                            button.alpha = 1f
                            showAiImage(imageBitmap)
                            promptInput.text.clear()
                            toast("3D Zen Garden view ready!")
                        }
                    }

                    override fun onError(errorMessage: String) {
                        handler.post {
                            progressBar3d.visibility = View.GONE
                            progressText3d.visibility = View.GONE
                            button.isEnabled = true
                            button.alpha = 1f
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("AI garden error")
                                .setMessage(errorMessage)
                                .setPositiveButton("OK", null)
                                .setCancelable(false)
                                .show()
                        }
                    }
                }
            )
        }

        ai3dBtn.setOnClickListener {
            val savedImage = loadSavedAiImage()
            if (savedImage != null) {
                showAiImage(savedImage)
            } else {
                requestAiImage(
                    garden.captureBitmap(),
                    "",
                    ai3dBtn
                )
            }
        }

        refineAiBtn.setOnClickListener {
            val sourceBitmap = currentAiImage
            val refinement = promptInput.text.toString().trim()
            if (sourceBitmap == null) {
                toast("Generate an image first.")
            } else if (refinement.isBlank()) {
                toast("Enter an instruction for the AI image.")
            } else {
                requestAiImage(sourceBitmap, refinement, refineAiBtn)
            }
        }
    }

    private fun timer() {
        //title("A little space to be.")
        //note("Choose your practice. Let the bells hold the time.")
        val box = card()
        status = text("Inactive", 15, MUTED)
        box.addView(status)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progressBar!!.max = 1000
        progressBar!!.progress = 0
        val pParams = LinearLayout.LayoutParams(-1, dp(10))
        pParams.setMargins(0, dp(4), 0, dp(12))
        box.addView(progressBar, pParams)
        timer = text("-00:00", 46, INK)
        timer!!.setTypeface(Typeface.MONOSPACE)
        timer!!.setGravity(Gravity.CENTER)
        box.addView(timer)
        val controls = LinearLayout(this)
        pause = button("Start", Runnable {
            val s = MeditationService.current
            if (s == null || !s.active()) {
                val list = store.routines()
                if (list.isEmpty()) {
                    toast("Create a routine in Routines first.")
                } else {
                    val idx = routineSpinner?.selectedItemPosition ?: 0
                    val selectedIndex = if (idx in list.indices) idx else 0
                    start(mutableListOf<Routine>(list[selectedIndex]))
                }
            } else {
                control(MeditationService.PAUSE)
            }
        })
        stop = button("Stop & Save", Runnable {
            AlertDialog.Builder(this).setTitle("End this practice?")
                .setMessage("Time already meditated will be saved to your logbook.")
                .setNegativeButton("Continue", null).setPositiveButton(
                    "End",
                    DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                        control(
                            MeditationService.STOP
                        )
                    }).show()
        })
        val sessionActive = MeditationService.current?.active() == true
        val pauseLabel = if (!sessionActive) "Start" else if (MeditationService.current?.state() == SessionEngine.State.PAUSED) "Resume" else "Pause"
        pause!!.text = pauseLabel
        setButtonIcon(pause!!, if (pauseLabel == "Pause") R.drawable.ic_pause else R.drawable.ic_play)
        setButtonIcon(stop!!, R.drawable.ic_stop)
        pause!!.isEnabled = true
        stop!!.isEnabled = sessionActive
        pause!!.alpha = 1f
        stop!!.alpha = if (sessionActive) 1f else 0.5f
        val pauseParams = LinearLayout.LayoutParams(0, -2, 1f)
        pauseParams.setMargins(0, 0, dp(4), 0)
        controls.addView(pause, pauseParams)

        val stopParams = LinearLayout.LayoutParams(0, -2, 1f)
        stopParams.setMargins(dp(4), 0, 0, 0)
        controls.addView(stop, stopParams)
        box.addView(controls)
        val routinesCard = card()
        this.routinesCard = routinesCard
        routinesCard.visibility = if (MeditationService.current == null) View.VISIBLE else View.GONE
        routinesCard.addView(text("Select Meditation Routine", 18, INK))
        val list = store.routines()
        if (list.isEmpty()) {
            routinesCard.addView(text("Create your first routine in Routines.", 15, MUTED))
        } else {
            val routineNames = list.map { p -> p.name + "  ·  " + description(p) }.toTypedArray()
            routineSpinner = select(routinesCard, null, routineNames, 0)
        }
        val sequenceButton = button("Build / Start a Sequence", Runnable { this.sequence() })
        setButtonIcon(sequenceButton, R.drawable.ic_sequence)
        val sequenceParams = LinearLayout.LayoutParams(-1, -2)
        sequenceParams.setMargins(0, dp(6), 0, dp(6))
        routinesCard.addView(sequenceButton, sequenceParams)
        val bells = card()
        bells.addView(text("Sounds", 18, INK))
        if (Routine.SOUNDS.size > 0) {
            val firstBtn = button(
                Routine.SOUNDS[0],
                Runnable { triggerSound(0) })
            val firstParams = LinearLayout.LayoutParams(-1, -2)
            firstParams.setMargins(0, dp(6), 0, dp(6))
            bells.addView(firstBtn, firstParams)
        }
        var row: LinearLayout? = null
        for (i in 1..<Routine.SOUNDS.size) {
            if ((i - 1) % 2 == 0) {
                row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                val rowParams = LinearLayout.LayoutParams(-1, -2)
                rowParams.setMargins(0, dp(6), 0, dp(6))
                bells.addView(row, rowParams)
            }
            val sound = i
            val btn = button(Routine.SOUNDS[sound], Runnable { triggerSound(sound) })
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            if ((i - 1) % 2 == 0) {
                lp.setMargins(0, 0, dp(4), 0)
            } else {
                lp.setMargins(dp(4), 0, 0, 0)
            }
            row!!.addView(btn, lp)
        }
    }

    private fun triggerSound(sound: Int) {
        val s = MeditationService.current
        if (s != null && s.active()) startService(
            Intent(
                this,
                MeditationService::class.java
            ).setAction(MeditationService.BELL).putExtra("sound", sound)
        )
        else preview(sound)
    }

    private fun description(p: Routine): String {
        if (p.mode == 1) return "Open end"
        if (p.mode == 2) return String.format(
            Locale.getDefault(),
            "Until %02d:%02d",
            p.untilHour,
            p.untilMinute
        )
        return p.minutes.toString() + " min"
    }

    private fun routines() {
        // title("Customize your Procedure")
        note("Create a routine of each kind of your meditation")
        val actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        val newRoutine = button("New Routine...", Runnable { editRoutine(Routine(), true) })
        val deleteAll = button("Delete all", Runnable {
            if (store.routines().isNotEmpty()) {
                AlertDialog.Builder(this).setTitle("Do you really want to delete all routines?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            store.saveRoutines(emptyList())
                            show("Routines")
                        }).show()
            }
        })
        for ((actionButton, iconRes) in listOf(
            newRoutine to R.drawable.ic_add,
            deleteAll to R.drawable.ic_delete
        )) {
            val icon = getDrawable(iconRes)!!.mutate()
            icon.setTintList(actionButton.textColors)
            icon.setBounds(0, 0, dp(24), dp(24))
            actionButton.setCompoundDrawablesRelative(null, icon, null, null)
            actionButton.compoundDrawablePadding = dp(4)
            actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
        }
        val routinesList = store.routines()
        deleteAll.isEnabled = routinesList.isNotEmpty()
        deleteAll.alpha = if (routinesList.isNotEmpty()) 1f else 0.5f

        val newParams = LinearLayout.LayoutParams(0, -2, 1f)
        newParams.setMargins(0, dp(6), dp(4), dp(6))
        actions.addView(newRoutine, newParams)
        val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
        deleteParams.setMargins(dp(4), dp(6), 0, dp(6))
        actions.addView(deleteAll, deleteParams)
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))

        for (p in routinesList) {
            val b = card()
            b.addView(text(p.name, 21, INK))
            b.addView(text(description(p) + " · " + p.delaySeconds + " sec preparation", 15, MUTED))
            val actions = LinearLayout(this)
            actions.orientation = LinearLayout.HORIZONTAL
            val startBtn = button("Start", Runnable { start(mutableListOf<Routine>(p)) })
            val startParams = LinearLayout.LayoutParams(0, -2, 1f)
            startParams.setMargins(0, dp(6), dp(4), dp(6))
            actions.addView(startBtn, startParams)

            val editBtn = button("Edit", Runnable { editRoutine(p.copy(), false) })
            val editParams = LinearLayout.LayoutParams(0, -2, 1f)
            editParams.setMargins(dp(4), dp(6), dp(4), dp(6))
            actions.addView(editBtn, editParams)

            val deleteBtn = button("Delete", Runnable {
                AlertDialog.Builder(this).setTitle("Delete " + p.name + "?")
                    .setMessage("Recorded meditations will stay in the logbook.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            val all = store.routines()
                            all.removeIf { x: Routine -> x.id == p.id }
                            store.saveRoutines(all)
                            show("Routines")
                        }).show()
            })
            val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
            deleteParams.setMargins(dp(4), dp(6), 0, dp(6))
            actions.addView(deleteBtn, deleteParams)
            for ((actionButton, iconRes) in listOf(
                startBtn to R.drawable.ic_play,
                editBtn to R.drawable.ic_edit,
                deleteBtn to R.drawable.ic_delete
            )) {
                val icon = getDrawable(iconRes)!!.mutate()
                icon.setTintList(actionButton.textColors)
                icon.setBounds(0, 0, dp(24), dp(24))
                actionButton.contentDescription = actionButton.text
                actionButton.tooltipText = actionButton.contentDescription
                actionButton.text = ""
                actionButton.textSize = 0f
                actionButton.includeFontPadding = false
                actionButton.gravity = Gravity.CENTER
                actionButton.setCompoundDrawablesRelative(null, icon, null, null)
                actionButton.compoundDrawablePadding = 0
                actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
            }
            b.addView(actions, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun field(box: LinearLayout, label: String?, value: String?, input: Int): EditText {
        box.addView(text(label, 14, MUTED))
        val e = EditText(this)
        e.setTextColor(INK)
        e.setText(value)
        e.setInputType(input)
        e.setSingleLine(input != (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        box.addView(e)
        return e
    }

    private fun slider(
        box: LinearLayout,
        label: String,
        minimum: Int,
        maximum: Int,
        value: Int,
        onChanged: ((Int) -> Unit)? = null
    ): SeekBar {
        val caption = text("$label: $value", 14, MUTED)
        box.addView(caption)
        val slider = SeekBar(this)
        slider.max = maximum
        slider.min = minimum
        slider.progress = value.coerceIn(minimum, maximum)
        slider.keyProgressIncrement = 1
        slider.contentDescription = label
        slider.minimumHeight = dp(48)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                caption.text = "$label: $progress"
                onChanged?.invoke(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
        caption.text = "$label: ${slider.progress}"
        box.addView(slider, LinearLayout.LayoutParams(-1, -2))
        return slider
    }

    private fun number(box: LinearLayout, label: String?, value: Int): EditText {
        return field(box, label, value.toString(), InputType.TYPE_CLASS_NUMBER)
    }

    private fun check(box: LinearLayout, label: String?, value: Boolean): CheckBox {
        val c = CheckBox(this)
        c.setText(label)
        c.setTextColor(INK)
        c.setChecked(value)
        box.addView(c)
        return c
    }

    private fun select(
        box: LinearLayout,
        label: String?,
        values: Array<out String>,
        selected: Int
    ): Spinner {
        label?.let { box.addView(text(it, 14, MUTED)) }
        val s = Spinner(this)
        val adapter = ArrayAdapter<String?>(this, android.R.layout.simple_spinner_dropdown_item, values)
        s.setAdapter(adapter)
        s.setSelection(selected)
        box.addView(s)
        return s
    }

    private fun form(): LinearLayout {
        val box = LinearLayout(this)
        box.setOrientation(LinearLayout.VERTICAL)
        box.setPadding(dp(20), dp(10), dp(20), dp(16))
        return box
    }

    private fun scroll(box: LinearLayout?): ScrollView {
        val scroll = ScrollView(this)
        scroll.addView(box)
        return scroll
    }

    private fun read(e: EditText, min: Int, max: Int, label: String?): Int {
        try {
            val n: Int = e.getText().toString().trim { it <= ' ' }.toInt()
            if (n >= min && n <= max) return n
        } catch (ignored: NumberFormatException) {
        }
        throw IllegalArgumentException(label + " must be between " + min + " and " + max + ".")
    }

    private fun getAudioFileName(uriString: String): String {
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

    private fun editRoutine(p: Routine, isNew: Boolean) {
        editing = p
        val b = form()
        val name = field(b, "Routine name", p.name, InputType.TYPE_CLASS_TEXT)

        val durationGroup = LinearLayout(this)
        durationGroup.orientation = LinearLayout.VERTICAL
        durationGroup.setPadding(dp(12), dp(10), dp(12), dp(10))
        durationGroup.setBackground(panel(CARD))
        val groupParams = LinearLayout.LayoutParams(-1, -2)
        groupParams.setMargins(0, dp(8), 0, dp(8))
        b.addView(durationGroup, groupParams)

        val mode = select(durationGroup, "Meditation mode", Routine.MODES, p.mode)

        val minutesLabel = text("Duration in minutes (1–1200)", 14, MUTED)
        durationGroup.addView(minutesLabel)
        val minutes = EditText(this)
        minutes.setTextColor(INK)
        minutes.setText(p.minutes.toString())
        minutes.setInputType(InputType.TYPE_CLASS_NUMBER)
        minutes.setSingleLine(true)
        durationGroup.addView(minutes)

        val until = button(
            String.format(
                Locale.getDefault(),
                "Until %02d:%02d",
                p.untilHour,
                p.untilMinute
            ), Runnable {})
        until.setOnClickListener(View.OnClickListener { v: View? ->
            TimePickerDialog(this, OnTimeSetListener { view: TimePicker?, h: Int, m: Int ->
                p.untilHour = h
                p.untilMinute = m
                until.setText(String.format(Locale.getDefault(), "Until %02d:%02d", h, m))
            }, p.untilHour, p.untilMinute, true).show()
        })
        durationGroup.addView(until)

        fun updateModeVisibility(pos: Int) {
            minutesLabel.visibility = if (pos == 0) View.VISIBLE else View.GONE
            minutes.visibility = if (pos == 0) View.VISIBLE else View.GONE
            until.visibility = if (pos == 2) View.VISIBLE else View.GONE
        }

        updateModeVisibility(p.mode)

        mode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateModeVisibility(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val delay = number(b, "Preparation in seconds (0–600)", p.delaySeconds)

        val startGroup = LinearLayout(this)
        startGroup.orientation = LinearLayout.VERTICAL
        startGroup.setPadding(dp(12), dp(10), dp(12), dp(10))
        startGroup.setBackground(panel(CARD))
        val startGroupParams = LinearLayout.LayoutParams(-1, -2)
        startGroupParams.setMargins(0, dp(8), 0, dp(8))
        b.addView(startGroup, startGroupParams)

        val startSound = select(startGroup, "Start signal", Routine.SOUNDS, p.startSound)
        val startCount = number(startGroup, "Number of start strikes (0–10)", p.startCount)

        val endGroup = LinearLayout(this)
        endGroup.orientation = LinearLayout.VERTICAL
        endGroup.setPadding(dp(12), dp(10), dp(12), dp(10))
        endGroup.setBackground(panel(CARD))
        val endGroupParams = LinearLayout.LayoutParams(-1, -2)
        endGroupParams.setMargins(0, dp(8), 0, dp(8))
        b.addView(endGroup, endGroupParams)

        val endSound = select(endGroup, "End signal", Routine.SOUNDS, p.endSound)
        val endCount = number(endGroup, "Number of end strikes (0–10)", p.endCount)

        val intervalGroup = LinearLayout(this)
        intervalGroup.orientation = LinearLayout.VERTICAL
        intervalGroup.setPadding(dp(12), dp(10), dp(12), dp(10))
        intervalGroup.setBackground(panel(CARD))
        val intervalGroupParams = LinearLayout.LayoutParams(-1, -2)
        intervalGroupParams.setMargins(0, dp(8), 0, dp(8))
        b.addView(intervalGroup, intervalGroupParams)

        val interval = number(intervalGroup, "Interval signal in minutes (1–300)", p.intervalMinutes)
        val intervalSound = select(intervalGroup, "Interval signal", Routine.SOUNDS, p.intervalSound)
        val intervalCount = number(intervalGroup, "Number of interval strikes (0-10)", p.intervalCount)

        val sound = check(b, "Enable sounds", p.sound)
        val vibration = check(b, "Vibrate on signals", p.vibration)
        val shake = check(b, "Shake to play mokugyo", p.shake)

        val backgroundAudioGroup = LinearLayout(this)
        backgroundAudioGroup.orientation = LinearLayout.VERTICAL
        backgroundAudioGroup.setPadding(dp(12), dp(10), dp(12), dp(10))
        backgroundAudioGroup.setBackground(panel(CARD))
        val backgroundAudioGroupParams = LinearLayout.LayoutParams(-1, -2)
        backgroundAudioGroupParams.setMargins(0, dp(8), 0, dp(8))
        b.addView(backgroundAudioGroup, backgroundAudioGroupParams)
        backgroundAudioGroup.addView(text("Background audio", 16, INK))

        val volume = slider(backgroundAudioGroup, "Volume", 0, 100, p.volume)
        val loop = check(backgroundAudioGroup, "Repeat background audio", p.loop)
        val hasAudio = p.audio.trim().isNotEmpty()
        val audio = text(
            getAudioFileName(p.audio),
            14,
            MUTED
        )
        backgroundAudioGroup.addView(audio)
        val collect = Runnable {
            p.name = name.getText().toString().trim { it <= ' ' }
            require(!(p.name.isEmpty() || p.name.length > 200)) { "Enter a name of 1–200 characters." }
            p.mode = mode.getSelectedItemPosition()
            p.minutes = if (p.mode == 0) read(minutes, 1, 1200, "Duration") else (minutes.text.toString().toIntOrNull() ?: p.minutes)
            p.delaySeconds = read(delay, 0, 600, "Preparation")
            p.intervalMinutes = read(interval, 1, 300, "Interval")
            p.startSound = startSound.getSelectedItemPosition()
            p.endSound = endSound.getSelectedItemPosition()
            p.intervalSound = intervalSound.getSelectedItemPosition()
            p.startCount = read(startCount, 0, 10, "Start strikes")
            p.endCount = read(endCount, 0, 10, "End strikes")
            p.intervalCount = read(intervalCount, 0, 10, "Interval strikes")
            p.volume = volume.progress
            p.sound = sound.isChecked()
            p.vibration = vibration.isChecked()
            p.shake = shake.isChecked()
            p.loop = loop.isChecked()
        }
        val dialog =
            AlertDialog.Builder(this).setTitle(if (isNew) "New Routine" else "Edit routine")
                .setView(scroll(b))
                .setNegativeButton(
                    "Cancel",
                    DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                        editing = null
                    }).setPositiveButton("Save", null).create()
        val audioActions = LinearLayout(this)
        audioActions.orientation = LinearLayout.HORIZONTAL

        val chooseAudioButton = button("Select...", Runnable {
            try {
                collect.run()
                dialog.dismiss()
                openDocument(AUDIO, "audio/*")
            } catch (e: Exception) {
                toast(e.message)
            }
        })
        setButtonIcon(chooseAudioButton, R.drawable.ic_edit)

        val removeAudioButton = button("Remove", Runnable {})
        setButtonIcon(removeAudioButton, R.drawable.ic_delete)
        removeAudioButton.setOnClickListener(View.OnClickListener { v: View? ->
            p.audio = ""
            audio.setText(getAudioFileName(p.audio))
            removeAudioButton.isEnabled = false
            removeAudioButton.alpha = 0.5f
        })
        removeAudioButton.isEnabled = hasAudio
        removeAudioButton.alpha = if (hasAudio) 1f else 0.5f

        audioActions.addView(chooseAudioButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, dp(6), dp(4), dp(6)) })
        audioActions.addView(removeAudioButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(6), 0, dp(6)) })
        backgroundAudioGroup.addView(audioActions)
        dialog.setOnShowListener(OnShowListener { d: DialogInterface? ->
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                View.OnClickListener { v: View? ->
                    try {
                        collect.run()
                        val all = store.routines()
                        all.removeIf { x: Routine -> x.id == p.id }
                        all.add(p.copy())
                        store.saveRoutines(all)
                        editing = null
                        dialog.dismiss()
                        show("Routines")
                    } catch (e: Exception) {
                        toast(e.message)
                    }
                })
        })
        dialog.show()
    }

    private fun sequence() {
        sequenceAddon.open { sequenceBuilder() }
    }

    private fun sequenceBuilder() {
        val available: MutableList<Routine> = ArrayList<Routine>()
        for (p in store.routines()) if (p.mode == 0) available.add(p)
        if (available.isEmpty()) {
            message(
                "Create a meditation routine first",
                "Sequences combine saved meditation routines in the order you choose. Use the 'Routine' button."
            )
            return
        }
        val b = form()
        val chosen: MutableList<Routine> = ArrayList<Routine>(store.sequence())

        val stepsContainer = LinearLayout(this)
        stepsContainer.orientation = LinearLayout.VERTICAL

        lateinit var redraw: Runnable

        val clearBtn = button("Clear the whole sequence", Runnable {
            if (!chosen.isEmpty()) {
                AlertDialog.Builder(this).setTitle("Are you sure to clear the whole sequence?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Clear",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            chosen.clear()
                            store.saveSequence(chosen)
                            redraw.run()
                        }).show()
            }
        })
        setButtonIcon(clearBtn, R.drawable.ic_delete)

        redraw = Runnable {
            stepsContainer.removeAllViews()
            if (chosen.isEmpty()) {
                val emptyText = text("No routine steps yet", 16, INK)
                stepsContainer.addView(emptyText)
            } else {
                for (i in chosen.indices) {
                    if (i == chosen.size - 1) {
                        val row = LinearLayout(this)
                        row.orientation = LinearLayout.HORIZONTAL
                        row.gravity = Gravity.CENTER_VERTICAL

                        val stepText = text("${i + 1}. ${chosen[i].name}", 16, INK)
                        val textParams = LinearLayout.LayoutParams(0, -2, 1f)
                        row.addView(stepText, textParams)

                        val removeBtn = button("", Runnable {
                            if (!chosen.isEmpty()) {
                                chosen.removeAt(chosen.size - 1)
                                store.saveSequence(chosen)
                                redraw.run()
                            }
                        })
                        val removeIcon = getDrawable(R.drawable.ic_delete)!!.mutate()
                        removeIcon.setTintList(removeBtn.textColors)
                        removeIcon.setBounds(0, 0, dp(24), dp(24))
                        removeBtn.contentDescription = "Remove the last routine"
                        removeBtn.tooltipText = removeBtn.contentDescription
                        removeBtn.text = ""
                        removeBtn.textSize = 0f
                        removeBtn.includeFontPadding = false
                        removeBtn.gravity = Gravity.CENTER
                        removeBtn.setCompoundDrawablesRelative(null, removeIcon, null, null)
                        removeBtn.compoundDrawablePadding = 0
                        removeBtn.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))

                        val removeParams = LinearLayout.LayoutParams(-2, -2)
                        removeParams.setMargins(dp(8), 0, 0, 0)
                        row.addView(removeBtn, removeParams)

                        stepsContainer.addView(row)
                    } else {
                        val stepText = text("${i + 1}. ${chosen[i].name}", 16, INK)
                        stepsContainer.addView(stepText)
                    }
                }
            }
            clearBtn.isEnabled = !chosen.isEmpty()
            clearBtn.alpha = if (chosen.isEmpty()) 0.5f else 1f
        }

        val addRow = LinearLayout(this)
        addRow.orientation = LinearLayout.HORIZONTAL

        val picker = Spinner(this)
        picker.setAdapter(
            ArrayAdapter<Routine>(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                available
            )
        )
        val pickerParams = LinearLayout.LayoutParams(0, -2, 1f)
        pickerParams.setMargins(0, dp(6), dp(4), dp(6))
        addRow.addView(picker, pickerParams)

        val addBtn = button("Add a routine", Runnable {
            if (chosen.size >= 20) {
                toast("A sequence can contain up to 20 steps.")
                return@Runnable
            }
            chosen.add(available.get(picker.getSelectedItemPosition()).copy())
            store.saveSequence(chosen)
            redraw.run()
        })
        val icon = getDrawable(R.drawable.ic_add)!!.mutate()
        icon.setTintList(addBtn.textColors)
        icon.setBounds(0, 0, dp(24), dp(24))
        addBtn.contentDescription = "Add a routine"
        addBtn.tooltipText = addBtn.contentDescription
        addBtn.text = ""
        addBtn.textSize = 0f
        addBtn.includeFontPadding = false
        addBtn.gravity = Gravity.CENTER
        addBtn.setCompoundDrawablesRelative(null, icon, null, null)
        addBtn.compoundDrawablePadding = 0
        addBtn.setPaddingRelative(dp(12), dp(12), dp(12), dp(12))

        val addParams = LinearLayout.LayoutParams(-2, -2)
        addParams.setMargins(dp(4), dp(6), 0, dp(6))
        addRow.addView(addBtn, addParams)

        b.addView(addRow)

        val stepsGroup = LinearLayout(this)
        stepsGroup.orientation = LinearLayout.VERTICAL
        stepsGroup.setPadding(dp(12), dp(10), dp(12), dp(10))
        stepsGroup.setBackground(panel(CARD))
        val stepsGroupParams = LinearLayout.LayoutParams(-1, -2)
        stepsGroupParams.setMargins(0, dp(8), 0, dp(8))
        stepsGroup.addView(text("Routine steps:", 16, INK))
        stepsGroup.addView(stepsContainer, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(8)) })
        stepsGroup.addView(clearBtn, LinearLayout.LayoutParams(-1, -2))
        b.addView(stepsGroup, stepsGroupParams)

        redraw.run()

        val d = AlertDialog.Builder(this).setTitle("Sequence").setView(scroll(b))
            .setNegativeButton("Back", null).setPositiveButton("Start", null).create()
        d.setOnShowListener(OnShowListener { v: DialogInterface? ->
            setButtonIcon(d.getButton(AlertDialog.BUTTON_NEGATIVE), R.drawable.ic_arrow_back)
            setButtonIcon(d.getButton(AlertDialog.BUTTON_POSITIVE), R.drawable.ic_play)
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                View.OnClickListener { w: View? ->
                    if (chosen.isEmpty()) {
                        toast("Add a step first.")
                        return@OnClickListener
                    }
                    store.saveSequence(chosen)
                    start(chosen)
                    d.dismiss()
                })
        })
        d.show()
    }

    private fun start(routines: List<Routine>) {
        if (MeditationService.current != null) {
            toast("End the current session before starting another.")
            show("Timer")
            return
        }
        val a = JSONArray()
        for (p in routines) a.put(p.json())
        pendingStart = a.toString()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(
            arrayOf<String>(Manifest.permission.POST_NOTIFICATIONS), NOTIFY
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
            if (results.size == 0 || results[0] != PackageManager.PERMISSION_GRANTED) toast("Notifications are off. Use the app to pause or stop.")
            launch()
        }
    }

    private fun control(action: String?) {
        if (MeditationService.current != null) startService(
            Intent(
                this,
                MeditationService::class.java
            ).setAction(action)
        )
    }

    private fun preview(sound: Int) {
        try {
            if (preview != null) preview!!.release()
            preview = MediaPlayer()
            getAssets().openFd(Routine.FILES[sound]).use { a ->
                preview!!.setDataSource(a.getFileDescriptor(), a.getStartOffset(), a.getLength())
            }
            preview!!.setOnCompletionListener(OnCompletionListener { p: MediaPlayer? ->
                p!!.release()
                if (preview === p) preview = null
            })
            preview!!.prepare()
            preview!!.start()
        } catch (e: Exception) {
            toast("Cannot play sound: " + e.message)
        }
    }

    @kotlin.Throws(JSONException::class)
    private fun chants() {
        // title("Words for your practice")
        note("Write chants or import (UTF-8) text files")
        val actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        val newChant = button("New...", Runnable { editChant(null) })
        val importText = button("Import...", Runnable { openDocument(CHANT_IMPORT, "text/*") })
        val deleteAll = button("Delete all", Runnable {
            if (store.chants().length() > 0) {
                AlertDialog.Builder(this).setTitle("Do you really want to delete all chants?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            store.saveChants(org.json.JSONArray())
                            show("Chants")
                        }).show()
            }
        })
        for ((actionButton, iconRes) in listOf(
            newChant to R.drawable.ic_add,
            importText to R.drawable.ic_import,
            deleteAll to R.drawable.ic_delete
        )) {
            val icon = getDrawable(iconRes)!!.mutate()
            icon.setTintList(actionButton.textColors)
            icon.setBounds(0, 0, dp(24), dp(24))
            actionButton.setCompoundDrawablesRelative(null, icon, null, null)
            actionButton.compoundDrawablePadding = dp(4)
            actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
        }
        val chantList = store.chants()
        deleteAll.isEnabled = chantList.length() > 0
        deleteAll.alpha = if (chantList.length() > 0) 1f else 0.5f

        val newChantParams = LinearLayout.LayoutParams(0, -2, 1f)
        newChantParams.setMargins(0, dp(6), dp(2), dp(6))
        actions.addView(newChant, newChantParams)
        val importParams = LinearLayout.LayoutParams(0, -2, 1f)
        importParams.setMargins(dp(2), dp(6), dp(2), dp(6))
        actions.addView(importText, importParams)
        val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
        deleteParams.setMargins(dp(2), dp(6), 0, dp(6))
        actions.addView(deleteAll, deleteParams)
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))
        val all = chantList
        for (i in 0..<all.length()) {
            val chant = all.getJSONObject(i)
            val b = card()
            b.addView(text(chant.getString("name"), 21, INK))
            val readBtn = button("Read", Runnable { readChant(chant) })
            val editBtn = button("Edit", Runnable { editChant(chant) })
            val exportBtn = button("Export Text...", Runnable {
                exportChant = chant.optString("text")
                createDocument(
                    CHANT_EXPORT,
                    "text/plain",
                    safeName(chant.optString("name")) + ".txt"
                )
            })
            val deleteBtn = button("Delete", Runnable {
                AlertDialog.Builder(this).setTitle("Delete this chant?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            remove("chant", chant.optString("id"))
                            show("Chants")
                        }).show()
            })
            val chantActions = listOf(
                readBtn to R.drawable.ic_read,
                editBtn to R.drawable.ic_edit,
                exportBtn to R.drawable.ic_export,
                deleteBtn to R.drawable.ic_delete
            )
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for ((column, action) in chantActions.withIndex()) {
                val (actionButton, iconRes) = action
                val icon = getDrawable(iconRes)!!.mutate()
                icon.setTintList(actionButton.textColors)
                icon.setBounds(0, 0, dp(24), dp(24))
                actionButton.contentDescription = actionButton.text
                actionButton.tooltipText = actionButton.contentDescription
                actionButton.text = ""
                actionButton.textSize = 0f
                actionButton.includeFontPadding = false
                actionButton.gravity = Gravity.CENTER
                actionButton.setCompoundDrawablesRelative(null, icon, null, null)
                actionButton.compoundDrawablePadding = 0
                actionButton.setPaddingRelative(dp(6), dp(8), dp(6), dp(8))

                val params = LinearLayout.LayoutParams(0, -2, 1f)
                params.setMargins(
                    if (column == 0) 0 else dp(2), dp(6),
                    if (column == chantActions.size - 1) 0 else dp(2), dp(6)
                )
                row.addView(actionButton, params)
            }
            b.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun editChant(existing: JSONObject?) {
        val b = form()
        val name = field(
            b,
            "Name",
            if (existing == null) "" else existing.optString("name"),
            InputType.TYPE_CLASS_TEXT
        )
        val words = field(
            b,
            "Text",
            if (existing == null) "" else existing.optString("text"),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        )
        words.setMinLines(8)
        words.setGravity(Gravity.TOP)

        val secureStore = SecureKeyStore(this)
        val apiKey = secureStore.getActiveApiKey()
        val provider = secureStore.getSelectedProvider()
        val providerName = if (provider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini"
        var aiPromptField: EditText? = null
        var aiButton: Button? = null
        var progressBar: ProgressBar? = null

        if (apiKey != null) {
            aiPromptField = field(
                b,
                "AI Prompt (Modify chant text)",
                "",
                InputType.TYPE_CLASS_TEXT
            )
            aiPromptField.hint = "e.g., Make it serene, rewrite into 4 stanzas..."

            progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            progressBar.isIndeterminate = true
            progressBar.visibility = View.GONE
            b.addView(progressBar, LinearLayout.LayoutParams(-1, dp(8)))

            aiButton = button("Modify with $providerName AI", Runnable {})
            setButtonIcon(aiButton, R.drawable.ic_edit)
            val aiParams = LinearLayout.LayoutParams(-1, -2)
            aiParams.setMargins(0, dp(6), 0, dp(6))
            b.addView(aiButton, aiParams)
        }

        val d = AlertDialog.Builder(this).setTitle("Chant").setView(scroll(b))
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()

        if (apiKey != null && aiButton != null && aiPromptField != null && progressBar != null) {
            val promptInput = aiPromptField
            val progressInd = progressBar
            val aiBtn = aiButton
            val client = AiApiClient(provider)

            aiBtn.setOnClickListener {
                val promptText = promptInput.text.toString().trim()
                if (promptText.isEmpty()) {
                    toast("Enter an AI prompt first.")
                    return@setOnClickListener
                }
                val currentText = words.text.toString()

                progressInd.visibility = View.VISIBLE
                aiBtn.isEnabled = false
                aiBtn.alpha = 0.5f
                d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = false

                client.modifyText(apiKey, currentText, promptText, object : AiApiClient.Callback {
                    override fun onSuccess(resultText: String) {
                        progressInd.visibility = View.GONE
                        aiBtn.isEnabled = true
                        aiBtn.alpha = 1f
                        d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
                        words.setText(resultText)
                        toast("Chant modified with AI.")
                    }

                    override fun onError(errorMessage: String) {
                        progressInd.visibility = View.GONE
                        aiBtn.isEnabled = true
                        aiBtn.alpha = 1f
                        d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
                        toast(errorMessage)
                    }
                })
            }
        }

        d.setOnShowListener(OnShowListener { v: DialogInterface? ->
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                View.OnClickListener { w: View? ->
                    try {
                        if (name.getText().toString().trim { it <= ' ' }.isEmpty()) {
                            toast("Enter a chant name.")
                            return@OnClickListener
                        }
                        val id = if (existing == null) UUID.randomUUID()
                            .toString() else existing.getString("id")
                        val a = without(store.chants(), id)
                        a.put(
                            JSONObject().put("id", id)
                                .put("name", name.getText().toString().trim { it <= ' ' })
                                .put("text", words.getText().toString())
                        )
                        store.saveChants(a)
                        d.dismiss()
                        show("Chants")
                    } catch (e: Exception) {
                        toast(e.message)
                    }
                })
        })
        d.show()
    }

    private fun readChant(chant: JSONObject) {
        val b = form()
        val chantView = text(chant.optString("text"), 23, INK)
        b.addView(chantView)
        slider(b, "Font size", 12, 40, 23) { progress ->
            chantView.textSize = progress.toFloat()
        }

        val mokugyoGroup = LinearLayout(this)
        mokugyoGroup.orientation = LinearLayout.VERTICAL
        mokugyoGroup.setPadding(dp(12), dp(10), dp(12), dp(10))
        mokugyoGroup.setBackground(panel(CARD))
        val groupParams = LinearLayout.LayoutParams(-1, -2)
        groupParams.setMargins(0, dp(8), 0, dp(8))
        b.addView(mokugyoGroup, groupParams)

        val tempo = slider(mokugyoGroup, "Mokugyo beats per minute", 10, 180, chantTempo) { progress ->
            chantTempo = progress
        }
        val rhythmActions = LinearLayout(this)
        rhythmActions.orientation = LinearLayout.HORIZONTAL
        val singleBeatBtn = button("Single beat", Runnable { preview(3) })
        setButtonIcon(singleBeatBtn, R.drawable.ic_meditation)
        val singleBeatParams = LinearLayout.LayoutParams(0, -2, 1f)
        singleBeatParams.setMargins(0, dp(6), dp(4), dp(6))
        rhythmActions.addView(singleBeatBtn, singleBeatParams)

        val auto = button("Start rhythm", Runnable {})
        setButtonIcon(auto, R.drawable.ic_play)
        val autoParams = LinearLayout.LayoutParams(0, -2, 1f)
        autoParams.setMargins(dp(4), dp(6), 0, dp(6))
        rhythmActions.addView(auto, autoParams)
        mokugyoGroup.addView(rhythmActions)

        auto.setOnClickListener(View.OnClickListener { v: View? ->
            if (chanting) {
                chanting = false
                handler.removeCallbacks(beat)
                auto.setText("Start rhythm")
                setButtonIcon(auto, R.drawable.ic_play)
            } else {
                chantTempo = tempo.progress
                chanting = true
                auto.setText("Stop rhythm")
                setButtonIcon(auto, R.drawable.ic_stop)
                handler.post(beat)
            }
        })
        val d = AlertDialog.Builder(this).setTitle(chant.optString("name")).setView(scroll(b))
            .setPositiveButton("Close", null).create()
        d.setOnDismissListener(DialogInterface.OnDismissListener { v: DialogInterface? ->
            chanting = false
            handler.removeCallbacks(beat)
        })
        d.show()
    }

    @kotlin.Throws(JSONException::class)
    private fun logs() {
        note("Your practice, remembered:")
        val a = store.logs()
        var total: Long = 0
        var today: Long = 0
        var week: Long = 0
        val date = LocalDate.now()
        val practiced: MutableSet<LocalDate?> = HashSet<LocalDate?>()
        val daily: MutableMap<LocalDate?, Long?> = HashMap<LocalDate?, Long?>()
        for (i in 0..<a.length()) {
            val e = a.getJSONObject(i)
            val duration = e.getLong("duration")
            total += duration
            val day = Instant.ofEpochMilli(e.getLong("start")).atZone(ZoneId.systemDefault())
                .toLocalDate()
            practiced.add(day)
            val prev = daily.get(day)
            daily.put(day, (if (prev != null) prev else 0L) + duration)
            if (day == date) today += duration
            if (!day.isBefore(date.minusDays(6)) && !day.isAfter(date)) week += duration
        }
        var streak = 0
        var cursor = if (practiced.contains(date)) date else date.minusDays(1)
        while (practiced.contains(cursor)) {
            streak++
            cursor = cursor.minusDays(1)
        }
        val stats = card()
        stats.addView(
            text(
                "Today: " + today / 60000 + " min     Last 7 days: " + week / 60000 + " min",
                17,
                INK
            )
        )
        stats.addView(
            text(
                a.length()
                    .toString() + "x | " + total / 60000 + " min total | " + streak + " days non-stop",
                15,
                MUTED
            )
        )
        var maximum: Long = 60000
        for (i in 0..6) {
            val `val` = daily.get(date.minusDays(i.toLong()))
            if (`val` != null) maximum = maxOf(maximum, `val`)
        }
        for (i in 6 downTo 0) {
            val day = date.minusDays(i.toLong())
            val `val` = daily.get(day)
            val amount = if (`val` != null) `val` else 0L
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER_VERTICAL
            val label = text(day.getDayOfWeek().toString().substring(0, 3), 10, MUTED)
            label.setPadding(0, 0, 0, 0)
            label.gravity = Gravity.CENTER_VERTICAL
            label.includeFontPadding = false
            row.addView(label, LinearLayout.LayoutParams(dp(42), dp(28)))
            val track = LinearLayout(this)
            val bar = View(this)
            bar.setBackground(panel(ACCENT))
            track.addView(bar, LinearLayout.LayoutParams(0, dp(8), amount.toFloat() / maximum))
            track.addView(
                View(this),
                LinearLayout.LayoutParams(0, dp(8), 1f - amount.toFloat() / maximum)
            )
            row.addView(track, LinearLayout.LayoutParams(0, dp(28), 1f))
            val amountLabel = text((amount / 60000).toString() + " min", 12, MUTED)
            amountLabel.setPadding(dp(6), 0, 0, 0)
            amountLabel.gravity = Gravity.CENTER_VERTICAL
            amountLabel.includeFontPadding = false
            row.addView(amountLabel)
            stats.addView(row)
        }
        val actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        val addMeditation = button("Meditation", Runnable { this.manualLog() })
        val deleteAll = button("Delete all", Runnable {
            if (store.logs().length() > 0) {
                AlertDialog.Builder(this).setTitle("Do you really want to delete all meditation entries?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            store.saveLogs(JSONArray())
                            show("Logs")
                        }).show()
            }
        })
        setButtonIcon(addMeditation, R.drawable.ic_add)
        setButtonIcon(deleteAll, R.drawable.ic_delete)
        deleteAll.isEnabled = a.length() > 0
        deleteAll.alpha = if (a.length() > 0) 1f else 0.5f

        val addParams = LinearLayout.LayoutParams(0, -2, 1f)
        addParams.setMargins(0, dp(6), dp(4), dp(6))
        actions.addView(addMeditation, addParams)
        val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
        deleteParams.setMargins(dp(4), dp(6), 0, dp(6))
        actions.addView(deleteAll, deleteParams)
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))
        val entries: MutableList<JSONObject> = ArrayList<JSONObject>()
        for (i in 0..<a.length()) entries.add(a.getJSONObject(i))
        entries.sortWith(Comparator { x: JSONObject?, y: JSONObject? ->
            java.lang.Long.compare(
                y!!.optLong("start"),
                x!!.optLong("start")
            )
        })
        if (entries.isEmpty()) note("Your first session will appear here.")
        for (e in entries) {
            val b = card()
            b.addView(text(e.optString("name"), 20, INK))
            val `when` =
                Instant.ofEpochMilli(e.optLong("start")).atZone(ZoneId.systemDefault()).format(
                    DateTimeFormatter.ofPattern("EEE, d MMM yyyy · HH:mm")
                )
            b.addView(
                text(
                    `when` + "\n" + MeditationService.format(e.optLong("duration")) + " · " + (if (e.optBoolean(
                            "completed"
                        )
                    ) "Completed" else "Ended early / open end"), 15, MUTED
                )
            )
            if (!e.optString("notes").isEmpty()) b.addView(text(e.optString("notes"), 16, INK))
            val notesBtn = button("Notes", Runnable {
                val form = form()
                val notes = field(
                    form,
                    "Notes",
                    e.optString("notes"),
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                )
                AlertDialog.Builder(this).setTitle("Meditation session notes").setView(scroll(form))
                    .setNegativeButton("Cancel", null).setPositiveButton(
                        "Save",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            try {
                                val fresh = store.logs()
                                for (k in 0..<fresh.length()) if (fresh.getJSONObject(k)
                                        .getString("id") == e.getString("id")
                                ) fresh.getJSONObject(k).put("notes", notes.getText().toString())
                                store.saveLogs(fresh)
                                show("Logbook")
                            } catch (ex: Exception) {
                                toast(ex.message)
                            }
                        }).show()
            })
            val actions = LinearLayout(this)
            actions.orientation = LinearLayout.HORIZONTAL
            val notesParams = LinearLayout.LayoutParams(0, -2, 1f)
            notesParams.setMargins(0, dp(6), dp(4), dp(6))
            actions.addView(notesBtn, notesParams)

            val deleteBtn = button("Delete", Runnable {
                AlertDialog.Builder(this).setTitle("Delete this meditation entry?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { d: DialogInterface?, w: Int ->
                            remove("log", e.optString("id"))
                            show("Logbook")
                        }).show()
            })
            val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
            deleteParams.setMargins(dp(4), dp(6), 0, dp(6))
            actions.addView(deleteBtn, deleteParams)
            for ((actionButton, iconRes) in listOf(
                notesBtn to R.drawable.ic_edit,
                deleteBtn to R.drawable.ic_delete
            )) {
                val icon = getDrawable(iconRes)!!.mutate()
                icon.setTintList(actionButton.textColors)
                icon.setBounds(0, 0, dp(24), dp(24))
                actionButton.contentDescription = actionButton.text
                actionButton.tooltipText = actionButton.contentDescription
                actionButton.text = ""
                actionButton.textSize = 0f
                actionButton.includeFontPadding = false
                actionButton.gravity = Gravity.CENTER
                actionButton.setCompoundDrawablesRelative(null, icon, null, null)
                actionButton.compoundDrawablePadding = 0
                actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
            }
            b.addView(actions, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun manualLog() {
        val b = form()
        val name = field(b, "Routine name", "Meditation", InputType.TYPE_CLASS_TEXT)
        val minutes = number(b, "Minutes (1–1200)", 30)
        val date = arrayOf<LocalDateTime?>(LocalDateTime.now().withSecond(0).withNano(0))
        val pick = button(date[0].toString(), Runnable {})
        setButtonIcon(pick, R.drawable.ic_tune)
        pick.setOnClickListener(View.OnClickListener { v: View? ->
            DatePickerDialog(this, OnDateSetListener { dp: DatePicker?, y: Int, m: Int, d: Int ->
                val selected = LocalDate.of(y, m + 1, d)
                TimePickerDialog(this, OnTimeSetListener { tp: TimePicker?, h: Int, min: Int ->
                    date[0] = selected.atTime(h, min)
                    pick.setText(date[0].toString())
                }, date[0]!!.getHour(), date[0]!!.getMinute(), true).show()
            }, date[0]!!.getYear(), date[0]!!.getMonthValue() - 1, date[0]!!.getDayOfMonth()).show()
        })
        b.addView(pick)
        val dialog = AlertDialog.Builder(this).setTitle("Meditation post-recording").setView(scroll(b))
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.setOnShowListener(OnShowListener { v: DialogInterface? ->
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                View.OnClickListener { w: View? ->
                    try {
                        val duration = read(minutes, 1, 1200, "Minutes") * 60000L
                        val start =
                            date[0]!!.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        require(start <= System.currentTimeMillis()) { "Choose a date in the past." }
                        require(!name.getText().toString().trim { it <= ' ' }
                            .isEmpty()) { "Enter a practice name." }
                        store.addLog(
                            name.getText().toString().trim { it <= ' ' },
                            start,
                            duration,
                            true
                        )
                        dialog.dismiss()
                        show("Logbook")
                    } catch (e: Exception) {
                        toast(e.message)
                    }
                })
        })
        dialog.show()
    }

    @kotlin.Throws(JSONException::class)
    private fun without(all: JSONArray, id: String?): JSONArray {
        val result = JSONArray()
        for (i in 0..<all.length()) if (all.getJSONObject(i)
                .getString("id") != id
        ) result.put(all.getJSONObject(i))
        return result
    }

    private fun remove(kind: String, id: String?) {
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

    private fun backup() {
        title("Keep your practice settings")
        note("Export routines, chants and your logbook as one JSON backup file. Restore merges adds the backup but keeps existing entries.")
        val exportBackup = button(
            "Export Backup",
            Runnable {
                createDocument(
                    EXPORT,
                    "application/json",
                    "MeditationGarden-" + LocalDate.now() + ".json"
                )
            })
        val restoreBackup = button("Restore Backup", Runnable {
            val s = MeditationService.current
            if (s != null) {
                toast("End the session before restoring a backup.")
                return@Runnable
            }
            openDocument(IMPORT, "*/*")
        })
        val actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        for ((index, action) in listOf(
            exportBackup to R.drawable.ic_export,
            restoreBackup to R.drawable.ic_import
        ).withIndex()) {
            val (actionButton, iconRes) = action
            val icon = getDrawable(iconRes)!!.mutate()
            icon.setTintList(actionButton.textColors)
            icon.setBounds(0, 0, dp(24), dp(24))
            actionButton.setCompoundDrawablesRelative(null, icon, null, null)
            actionButton.compoundDrawablePadding = dp(4)
            actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
            val params = LinearLayout.LayoutParams(0, -2, 1f)
            params.setMargins(
                if (index == 0) 0 else dp(4), dp(6),
                if (index == 0) dp(4) else 0, dp(6)
            )
            actions.addView(actionButton, params)
        }
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))
        note("The system file picker can save to OneDrive, Google Drive, or another installed document provider. Background audio files must be selected again on a new device.")

        val aiCard = card()
        aiCard.addView(text("AI Provider & API Keys", 18, INK))

        val secureStore = SecureKeyStore(this)
        val selectedProvider = secureStore.getSelectedProvider()

        val providerGroup = RadioGroup(this)
        providerGroup.orientation = RadioGroup.HORIZONTAL

        val geminiRadio = RadioButton(this).apply {
            text = "Gemini AI"
            isChecked = selectedProvider == SecureKeyStore.PROVIDER_GEMINI
            setPadding(0, 0, dp(16), 0)
        }
        val openAiRadio = RadioButton(this).apply {
            text = "OpenAI"
            isChecked = selectedProvider == SecureKeyStore.PROVIDER_OPENAI
        }
        providerGroup.addView(geminiRadio)
        providerGroup.addView(openAiRadio)
        aiCard.addView(providerGroup, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(8)) })

        providerGroup.setOnCheckedChangeListener { _, checkedId ->
            val newProvider = if (checkedId == openAiRadio.id) SecureKeyStore.PROVIDER_OPENAI else SecureKeyStore.PROVIDER_GEMINI
            secureStore.setSelectedProvider(newProvider)
            val name = if (newProvider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini AI"
            toast("Active AI Provider: $name")
        }

        // 1. Gemini Section
        aiCard.addView(text("Gemini API Key", 15, INK))
        val geminiKeyStatusText = text(
            if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)) "Configured: " + secureStore.getMaskedApiKey(SecureKeyStore.PROVIDER_GEMINI)
            else "No Gemini API key configured",
            14,
            MUTED
        )
        aiCard.addView(geminiKeyStatusText)

        val geminiActions = LinearLayout(this)
        geminiActions.orientation = LinearLayout.HORIZONTAL

        val setGeminiKeyBtn = button(if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)) "Change Gemini Key" else "Set Gemini Key", Runnable {
            showSetApiKeyDialog(secureStore, SecureKeyStore.PROVIDER_GEMINI, geminiKeyStatusText)
        })
        setButtonIcon(setGeminiKeyBtn, R.drawable.ic_edit)

        val removeGeminiKeyBtn = button("Remove Gemini Key", Runnable {
            secureStore.removeApiKey(SecureKeyStore.PROVIDER_GEMINI)
            geminiKeyStatusText.text = "No Gemini API key configured"
            toast("Gemini API key removed.")
            show("Settings")
        })
        setButtonIcon(removeGeminiKeyBtn, R.drawable.ic_delete)
        removeGeminiKeyBtn.isEnabled = secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)
        removeGeminiKeyBtn.alpha = if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)) 1f else 0.5f

        geminiActions.addView(setGeminiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, dp(6), dp(4), dp(6)) })
        geminiActions.addView(removeGeminiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(6), 0, dp(6)) })
        aiCard.addView(geminiActions)

        // 2. OpenAI Section
        val openAiTitle = text("OpenAI API Key", 15, INK)
        openAiTitle.setPadding(0, dp(8), 0, 0)
        aiCard.addView(openAiTitle)

        val openAiKeyStatusText = text(
            if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)) "Configured: " + secureStore.getMaskedApiKey(SecureKeyStore.PROVIDER_OPENAI)
            else "No OpenAI API key configured",
            14,
            MUTED
        )
        aiCard.addView(openAiKeyStatusText)

        val openAiActions = LinearLayout(this)
        openAiActions.orientation = LinearLayout.HORIZONTAL

        val setOpenAiKeyBtn = button(if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)) "Change OpenAI Key" else "Set OpenAI Key", Runnable {
            showSetApiKeyDialog(secureStore, SecureKeyStore.PROVIDER_OPENAI, openAiKeyStatusText)
        })
        setButtonIcon(setOpenAiKeyBtn, R.drawable.ic_edit)

        val removeOpenAiKeyBtn = button("Remove OpenAI Key", Runnable {
            secureStore.removeApiKey(SecureKeyStore.PROVIDER_OPENAI)
            openAiKeyStatusText.text = "No OpenAI API key configured"
            toast("OpenAI API key removed.")
            show("Settings")
        })
        setButtonIcon(removeOpenAiKeyBtn, R.drawable.ic_delete)
        removeOpenAiKeyBtn.isEnabled = secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)
        removeOpenAiKeyBtn.alpha = if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)) 1f else 0.5f

        openAiActions.addView(setOpenAiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, dp(6), dp(4), dp(6)) })
        openAiActions.addView(removeOpenAiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(6), 0, dp(6)) })
        aiCard.addView(openAiActions)

        command("About Meditation Garden", Runnable {
            AlertDialog.Builder(this)
                .setTitle("Meditation Garden")
                .setIcon(applicationInfo.icon)
                .setMessage("Version 1.0.0")
                .setPositiveButton("OK", null)
                .show()
        })
    }

    private fun showSetApiKeyDialog(secureStore: SecureKeyStore, provider: String, keyStatusText: TextView) {
        val providerName = if (provider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini"
        val form = form()
        val keyField = field(form, "$providerName API Key", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Set $providerName API Key")
            .setView(scroll(form))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val input = keyField.text.toString()
                try {
                    secureStore.saveApiKey(provider, input)
                    keyStatusText.text = "Configured: " + secureStore.getMaskedApiKey(provider)
                    toast("$providerName API key saved securely.")
                    dialog.dismiss()
                    show("Settings")
                } catch (e: IllegalArgumentException) {
                    toast(e.message ?: "Invalid API key")
                } catch (e: Exception) {
                    toast("Could not save API key securely: " + e.message)
                }
            }
        }
        dialog.show()
    }

    private fun createDocument(request: Int, mime: String?, name: String?) {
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

    private fun openDocument(request: Int, mime: String?) {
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
        if (result != RESULT_OK || data == null || data.getData() == null) {
            if (request == AUDIO && editing != null) editRoutine(
                editing!!,
                !hasRoutine(editing!!.id)
            )
            return
        }
        val uri = data.getData()
        try {
            if (request == AUDIO) {
                try {
                    getContentResolver().takePersistableUriPermission(
                        uri!!,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: SecurityException) {
                    toast("This provider cannot keep access to audio. Choose a local file if playback later fails.")
                }
                if (editing != null) {
                    editing!!.audio = uri.toString()
                    editRoutine(editing!!, !hasRoutine(editing!!.id))
                }
            } else if (request == EXPORT || request == CHANT_EXPORT) {
                val value =
                    (if (request == MainActivity.Companion.EXPORT) store.backup() else exportChant)!!
                getContentResolver().openOutputStream(uri!!, "wt").use { output ->
                    if (output == null) throw IOException("Cannot open destination")
                    output.write(value.toByteArray(StandardCharsets.UTF_8))
                }
                toast("Export saved.")
            } else if (request == IMPORT) {
                if (MeditationService.current != null) throw IOException("End the session before restoring.")
                store.restore(readText(uri!!, 5 * 1024 * 1024))
                toast("Backup restored.")
                show(page!!)
            } else if (request == CHANT_IMPORT) {
                val chant = JSONObject().put("id", UUID.randomUUID().toString())
                    .put("name", "Imported chant").put("text", readText(uri!!, 1024 * 1024))
                editChant(chant)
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
        getContentResolver().openInputStream(uri).use { `in` ->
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

    private fun safeName(name: String): String {
        return name.replace("[^a-zA-Z0-9 _-]".toRegex(), "_")
    }

    private fun message(title: String?, detail: String?) {
        AlertDialog.Builder(this).setTitle(title).setMessage(detail).setPositiveButton("OK", null)
            .show()
    }

    private fun toast(value: String?) {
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
        private const val EXPORT = 10
        private const val IMPORT = 11
        private const val AUDIO = 12
        private const val CHANT_IMPORT = 13
        private const val CHANT_EXPORT = 14
        private const val NOTIFY = 15
    }
}
