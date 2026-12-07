package at.koan.meditationgarden

import android.app.AlertDialog
import android.content.DialogInterface
import android.content.DialogInterface.OnShowListener
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.AdapterView.OnItemSelectedListener
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Renders the Zen Garden tab and 3D AI view generation.
 */
class GardenScreen(
    private val host: MainActivity,
    private val ui: UiHelpers,
    private val store: Store,
    private val content: LinearLayout
) {

    fun show() {
        val zenHintText = "Drag slowly to rake your little Zen Garden, outline a stone, or plant grass. While raking, use Volume Up/Down to turn the rake, or align it with two fingers. Your garden saves automatically."
        val aiHintText = "You can manipulate the image by adding your change request and hitting the \"AI\" button. If the image fits, press the \"back\" button to return to 2D mode. The image is saved unless you change the 2D picture."
        val zenHint = ui.text(zenHintText, 15, UiHelpers.MUTED)
        content.addView(zenHint)
        val garden = ZenGardenView(host)
        host.gardenView = garden
        val toolRow = LinearLayout(host)
        toolRow.orientation = LinearLayout.HORIZONTAL
        toolRow.gravity = Gravity.CENTER_VERTICAL
        val tool = ui.select(toolRow, "Garden Object:", arrayOf<String>("Rake", "Stone", "Grass"), 0)
        val toolParams = LinearLayout.LayoutParams(0, -2, 1f)
        toolParams.marginStart = ui.dp(12)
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
        val tools = LinearLayout(host)
        val undo = ui.button("Undo", Runnable { garden.undo() })
        val undoParams = LinearLayout.LayoutParams(0, -2, 1f)
        undoParams.setMargins(0, 0, ui.dp(4), 0)
        tools.addView(undo, undoParams)

        val redo = ui.button("Redo", Runnable { garden.redo() })
        val redoParams = LinearLayout.LayoutParams(0, -2, 1f)
        redoParams.setMargins(ui.dp(4), 0, ui.dp(4), 0)
        tools.addView(redo, redoParams)

        val newBtn = ui.button("New", Runnable {
            AlertDialog.Builder(host).setTitle("Start with a new Zen Garden?")
                .setMessage("This removes the stones and grass and smooths out the sand leaving an even surface.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(
                    "Clear",
                    DialogInterface.OnClickListener { _, _ -> garden.clear() })
                .show()
        })
        val newParams = LinearLayout.LayoutParams(0, -2, 1f)
        newParams.setMargins(ui.dp(4), 0, ui.dp(4), 0)
        tools.addView(newBtn, newParams)
        garden.setOnChanged(Runnable {
            undo.isEnabled = garden.canUndo()
            redo.isEnabled = garden.canRedo()
            File(host.filesDir, "zen_garden_ai.png").delete()
        })
        undo.isEnabled = garden.canUndo()
        redo.isEnabled = garden.canRedo()
        content.addView(tools)
        val rakeOptions = ui.button("Options", Runnable {
            val b = ui.form()
            val teeth = ui.slider(b, "Teeth", 1, 20, garden.teeth)
            val spacing = ui.slider(b, "Tooth spacing", 2, 15, garden.spacing)
            val angle = ui.slider(b, "Rake angle (degrees)", 0, 180, garden.angle)
            val strength = ui.slider(b, "Strength (higher is darker)", 1, 10, garden.strength)
            val dialog = AlertDialog.Builder(host).setTitle("Rake options").setView(ui.scroll(b))
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
            dialog.setOnShowListener(OnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                    View.OnClickListener {
                        try {
                            garden.configure(
                                teeth.progress,
                                spacing.progress,
                                angle.progress,
                                strength.progress
                            )
                            dialog.dismiss()
                        } catch (e: Exception) {
                            host.toast(e.message)
                        }
                    })
            })
            dialog.show()
        })
        val rakeParams = LinearLayout.LayoutParams(0, -2, 1f)
        rakeParams.setMargins(ui.dp(4), 0, ui.dp(4), 0)
        tools.addView(rakeOptions, rakeParams)

        val ai3dBtn = ui.button("3D", Runnable {})
        val ai3dParams = LinearLayout.LayoutParams(0, -2, 1f)
        ai3dParams.setMargins(ui.dp(4), 0, 0, 0)
        tools.addView(ai3dBtn, ai3dParams)

        ui.iconOnlyButtons(listOf(
            undo to R.drawable.ic_undo,
            redo to R.drawable.ic_redo,
            newBtn to R.drawable.ic_add,
            rakeOptions to R.drawable.ic_tune,
            ai3dBtn to R.drawable.ic_ai
        ))

        var currentAiImage: Bitmap? = null
        val savedAiImageFile = File(host.filesDir, "zen_garden_ai.png")
        val gardenContainer = FrameLayout(host)
        val gardenParams = LinearLayout.LayoutParams(-1, ui.dp(480))
        gardenParams.setMargins(0, ui.dp(12), 0, ui.dp(12))

        val imageView3d = ImageView(host)
        imageView3d.scaleType = ImageView.ScaleType.CENTER_CROP
        imageView3d.visibility = View.GONE

        val topControls = LinearLayout(host)
        topControls.orientation = LinearLayout.HORIZONTAL
        topControls.gravity = Gravity.CENTER_VERTICAL
        topControls.visibility = View.GONE

        val refineControls = LinearLayout(host)
        refineControls.orientation = LinearLayout.HORIZONTAL
        refineControls.gravity = Gravity.CENTER_VERTICAL
        refineControls.visibility = View.GONE

        val exportRow = LinearLayout(host)
        exportRow.orientation = LinearLayout.HORIZONTAL
        exportRow.visibility = View.GONE

        val exportPngBtn = ui.button("Export as PNG...", Runnable {
            if (savedAiImageFile.exists()) {
                host.createDocument(GARDEN_EXPORT, "image/png", "ZenGarden-3D.png")
            } else {
                host.toast("No 3D image to export.")
            }
        })
        ui.setButtonIcon(exportPngBtn, R.drawable.ic_export)

        val exportJpgBtn = ui.button("Export as JPG...", Runnable {
            if (savedAiImageFile.exists()) {
                host.createDocument(GARDEN_EXPORT_JPG, "image/jpeg", "ZenGarden-3D.jpg")
            } else {
                host.toast("No 3D image to export.")
            }
        })
        ui.setButtonIcon(exportJpgBtn, R.drawable.ic_export)

        val pngParams = LinearLayout.LayoutParams(0, -2, 1f)
        pngParams.setMargins(0, ui.dp(8), ui.dp(4), 0)
        exportRow.addView(exportPngBtn, pngParams)

        val jpgParams = LinearLayout.LayoutParams(0, -2, 1f)
        jpgParams.setMargins(ui.dp(4), ui.dp(8), 0, 0)
        exportRow.addView(exportJpgBtn, jpgParams)

        val backToCanvasBtn = ui.button("Back to 2D", Runnable {
            gardenParams.height = ui.dp(480)
            gardenContainer.layoutParams = gardenParams
            imageView3d.visibility = View.GONE
            topControls.visibility = View.GONE
            refineControls.visibility = View.GONE
            exportRow.visibility = View.GONE
            tools.visibility = View.VISIBLE
            garden.visibility = View.VISIBLE
            toolRow.visibility = View.VISIBLE
            zenHint.text = zenHintText
        })
        val imageBackParams = LinearLayout.LayoutParams(ui.dp(60), -2)
        imageBackParams.setMargins(0, ui.dp(8), ui.dp(4), 0)
        topControls.addView(backToCanvasBtn, imageBackParams)

        val promptInput = EditText(host)
        promptInput.hint = "Image change request>"
        promptInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        promptInput.setSingleLine(true)
        val promptParams = LinearLayout.LayoutParams(0, -2, 1f)
        promptParams.setMargins(0, ui.dp(8), ui.dp(4), 0)
        refineControls.addView(promptInput, promptParams)

        val refineAiBtn = ui.button("AI", Runnable {})
        val refineParams = LinearLayout.LayoutParams(ui.dp(60), -2)
        refineParams.setMargins(ui.dp(4), ui.dp(8), 0, 0)
        refineControls.addView(refineAiBtn, refineParams)

        ui.iconOnlyButtons(listOf(
            backToCanvasBtn to R.drawable.ic_arrow_back,
            refineAiBtn to R.drawable.ic_ai
        ))
        backToCanvasBtn.contentDescription = "Back to 2D canvas"
        backToCanvasBtn.tooltipText = "Back to 2D canvas"
        refineAiBtn.contentDescription = "Refine AI image"
        refineAiBtn.tooltipText = "Refine AI image"

        gardenContainer.addView(garden, FrameLayout.LayoutParams(-1, -1))
        gardenContainer.addView(imageView3d, FrameLayout.LayoutParams(-1, -1))

        val progressBar3d = ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal)
        progressBar3d.max = 100
        progressBar3d.isIndeterminate = true
        progressBar3d.visibility = View.GONE
        val progressText3d = ui.text("Generating image...", 12, UiHelpers.MUTED)
        progressText3d.visibility = View.GONE

        val progressParams = LinearLayout.LayoutParams(-1, ui.dp(4))
        progressParams.topMargin = ui.dp(4)
        content.addView(progressBar3d, progressParams)
        content.addView(progressText3d, LinearLayout.LayoutParams(-1, -2))
        content.addView(topControls, LinearLayout.LayoutParams(-1, -2))
        content.addView(gardenContainer, gardenParams)
        content.addView(refineControls, LinearLayout.LayoutParams(-1, -2))
        val exportRowParams = LinearLayout.LayoutParams(-1, -2)
        exportRowParams.topMargin = ui.dp(12)
        content.addView(exportRow, exportRowParams)

        fun saveAiImage(imageBitmap: Bitmap): Boolean {
            return try {
                FileOutputStream(savedAiImageFile).use { output ->
                    imageBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
                true
            } catch (_: IOException) {
                false
            }
        }

        fun showAiImage(imageBitmap: Bitmap) {
            currentAiImage = imageBitmap
            gardenParams.height = ui.dp(320)
            gardenContainer.layoutParams = gardenParams
            imageView3d.setImageBitmap(imageBitmap)
            imageView3d.background = ui.panel(UiHelpers.CARD)
            garden.visibility = View.GONE
            toolRow.visibility = View.GONE
            zenHint.text = aiHintText
            imageView3d.visibility = View.VISIBLE
            tools.visibility = View.GONE
            topControls.visibility = View.VISIBLE
            refineControls.visibility = View.VISIBLE
            exportRow.visibility = View.VISIBLE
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
            val secureStore = SecureKeyStore(host)
            val provider = secureStore.getSelectedProvider()
            val apiKey = secureStore.getActiveApiKey()
            val providerName = if (provider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini"
            if (apiKey == null) {
                host.toast("Set an $providerName API key in Settings first.")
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
                        host.handler.post {
                            progressBar3d.isIndeterminate = false
                            progressBar3d.progress = percent.coerceIn(0, 100)
                            progressText3d.text = "Generating image... $percent% (estimated)"
                        }
                    }

                    override fun onSuccess(imageBitmap: Bitmap) {
                        val saved = saveAiImage(imageBitmap)
                        host.handler.post {
                            if (!saved) {
                                host.toast("Could not save the generated image.")
                            }
                            progressBar3d.visibility = View.GONE
                            progressText3d.visibility = View.GONE
                            button.isEnabled = true
                            button.alpha = 1f
                            showAiImage(imageBitmap)
                            promptInput.text.clear()
                            store.incrementImageGenCount()
                            host.toast("3D Zen Garden view ready!")
                            host.checkAndPromptRating()
                        }
                    }

                    override fun onError(errorMessage: String) {
                        host.handler.post {
                            progressBar3d.visibility = View.GONE
                            progressText3d.visibility = View.GONE
                            button.isEnabled = true
                            button.alpha = 1f
                            AlertDialog.Builder(host)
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
                host.toast("Generate an image first.")
            } else if (refinement.isBlank()) {
                host.toast("Enter an instruction for the AI image.")
            } else {
                requestAiImage(sourceBitmap, refinement, refineAiBtn)
            }
        }
    }

    companion object {
        internal const val GARDEN_EXPORT = 15
        internal const val GARDEN_EXPORT_JPG = 16
    }
}
