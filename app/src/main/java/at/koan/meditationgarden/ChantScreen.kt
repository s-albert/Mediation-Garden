package at.koan.meditationgarden

import android.app.AlertDialog
import android.content.DialogInterface
import android.content.DialogInterface.OnShowListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/**
 * Renders the Chants tab and the edit/read-chant dialogs.
 */
class ChantScreen(
    private val host: MainActivity,
    private val ui: UiHelpers,
    private val store: Store,
    private val content: LinearLayout
) {

    @Throws(JSONException::class)
    fun show() {
        ui.note(content, "Write chants or import (UTF-8) text files")
        val actions = LinearLayout(host)
        actions.orientation = LinearLayout.HORIZONTAL
        val newChant = ui.button("New...", Runnable { editChant(null) })
        val importText = ui.button("Import...", Runnable { host.openDocument(CHANT_IMPORT, "text/*") })
        val deleteAll = ui.button("Delete all", Runnable {
            if (store.chants().length() > 0) {
                AlertDialog.Builder(host).setTitle("Do you really want to delete all chants?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { _, _ ->
                            store.saveChants(org.json.JSONArray())
                            host.show("Chants")
                        }).show()
            }
        })
        ui.topIconButtons(listOf(
            newChant to R.drawable.ic_add,
            importText to R.drawable.ic_import,
            deleteAll to R.drawable.ic_delete
        ))
        val chantList = store.chants()
        deleteAll.isEnabled = chantList.length() > 0
        deleteAll.alpha = if (chantList.length() > 0) 1f else 0.5f

        val newChantParams = LinearLayout.LayoutParams(0, -2, 1f)
        newChantParams.setMargins(0, ui.dp(6), ui.dp(2), ui.dp(6))
        actions.addView(newChant, newChantParams)
        val importParams = LinearLayout.LayoutParams(0, -2, 1f)
        importParams.setMargins(ui.dp(2), ui.dp(6), ui.dp(2), ui.dp(6))
        actions.addView(importText, importParams)
        val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
        deleteParams.setMargins(ui.dp(2), ui.dp(6), 0, ui.dp(6))
        actions.addView(deleteAll, deleteParams)
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))

        for (i in 0..<chantList.length()) {
            val chant = chantList.getJSONObject(i)
            val b = ui.card(content)
            b.addView(ui.text(chant.getString("name"), 21, UiHelpers.INK))
            val readBtn = ui.button("Read", Runnable { readChant(chant) })
            val editBtn = ui.button("Edit", Runnable { editChant(chant) })
            val exportBtn = ui.button("Export Text...", Runnable {
                host.exportChant = chant.optString("text")
                host.createDocument(CHANT_EXPORT, "text/plain", host.safeName(chant.optString("name")) + ".txt")
            })
            val deleteBtn = ui.button("Delete", Runnable {
                AlertDialog.Builder(host).setTitle("Delete this chant?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { _, _ ->
                            host.remove("chant", chant.optString("id"))
                            host.show("Chants")
                        }).show()
            })
            val chantActions = listOf(
                readBtn to R.drawable.ic_read,
                editBtn to R.drawable.ic_edit,
                exportBtn to R.drawable.ic_export,
                deleteBtn to R.drawable.ic_delete
            )
            val row = LinearLayout(host)
            row.orientation = LinearLayout.HORIZONTAL
            for ((column, action) in chantActions.withIndex()) {
                val (actionButton, iconRes) = action
                val icon = host.getDrawable(iconRes)!!.mutate()
                icon.setTintList(actionButton.textColors)
                icon.setBounds(0, 0, ui.dp(24), ui.dp(24))
                actionButton.contentDescription = actionButton.text
                actionButton.tooltipText = actionButton.contentDescription
                actionButton.text = ""
                actionButton.textSize = 0f
                actionButton.includeFontPadding = false
                actionButton.gravity = Gravity.CENTER
                actionButton.setCompoundDrawablesRelative(null, icon, null, null)
                actionButton.compoundDrawablePadding = 0
                actionButton.setPaddingRelative(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(8))

                val params = LinearLayout.LayoutParams(0, -2, 1f)
                params.setMargins(
                    if (column == 0) 0 else ui.dp(2), ui.dp(6),
                    if (column == chantActions.size - 1) 0 else ui.dp(2), ui.dp(6)
                )
                row.addView(actionButton, params)
            }
            b.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    internal fun editChant(existing: JSONObject?) {
        val b = ui.form()
        val name = ui.field(b, "Name", existing?.optString("name") ?: "", InputType.TYPE_CLASS_TEXT)
        val words = ui.field(
            b, "Text", existing?.optString("text") ?: "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        )
        words.minLines = 8
        words.gravity = Gravity.TOP

        val secureStore = SecureKeyStore(host)
        val apiKey = secureStore.getActiveApiKey()
        val provider = secureStore.getSelectedProvider()
        val providerName = if (provider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini"
        var aiPromptField: EditText? = null
        var aiButton: Button? = null
        var progressBar: ProgressBar? = null

        if (apiKey != null) {
            aiPromptField = ui.field(b, "AI Prompt (Modify chant text)", "", InputType.TYPE_CLASS_TEXT)
            aiPromptField.hint = "e.g., Make it serene, rewrite into 4 stanzas..."

            progressBar = ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal)
            progressBar.isIndeterminate = true
            progressBar.visibility = View.GONE
            b.addView(progressBar, LinearLayout.LayoutParams(-1, ui.dp(8)))

            aiButton = ui.button("Modify with $providerName AI", Runnable {})
            ui.setButtonIcon(aiButton, R.drawable.ic_edit)
            val aiParams = LinearLayout.LayoutParams(-1, -2)
            aiParams.setMargins(0, ui.dp(6), 0, ui.dp(6))
            b.addView(aiButton, aiParams)
        }

        val d = AlertDialog.Builder(host).setTitle("Chant").setView(ui.scroll(b))
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()

        if (apiKey != null && aiButton != null && aiPromptField != null && progressBar != null) {
            val promptInput = aiPromptField
            val progressInd = progressBar
            val aiBtn = aiButton
            val client = AiApiClient(provider)

            aiBtn.setOnClickListener {
                val promptText = promptInput.text.toString().trim()
                if (promptText.isEmpty()) {
                    host.toast("Enter an AI prompt first.")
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
                        host.toast("Chant modified with AI.")
                    }

                    override fun onError(errorMessage: String) {
                        progressInd.visibility = View.GONE
                        aiBtn.isEnabled = true
                        aiBtn.alpha = 1f
                        d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
                        host.toast(errorMessage)
                    }
                })
            }
        }

        d.setOnShowListener(OnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    if (name.text.toString().trim { it <= ' ' }.isEmpty()) {
                        host.toast("Enter a chant name.")
                        return@setOnClickListener
                    }
                    val id = existing?.getString("id") ?: UUID.randomUUID().toString()
                    val a = host.without(store.chants(), id)
                    a.put(
                        JSONObject().put("id", id)
                            .put("name", name.text.toString().trim { it <= ' ' })
                            .put("text", words.text.toString())
                    )
                    store.saveChants(a)
                    d.dismiss()
                    host.show("Chants")
                } catch (e: Exception) {
                    host.toast(e.message)
                }
            }
        })
        d.show()
    }

    private fun readChant(chant: JSONObject) {
        val b = ui.form()
        val chantView = ui.text(chant.optString("text"), 23, UiHelpers.INK)
        b.addView(chantView)
        ui.slider(b, "Font size", 12, 40, 23) { progress ->
            chantView.textSize = progress.toFloat()
        }

        val mokugyoGroup = LinearLayout(host)
        mokugyoGroup.orientation = LinearLayout.VERTICAL
        mokugyoGroup.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        mokugyoGroup.background = ui.panel(UiHelpers.CARD)
        val groupParams = LinearLayout.LayoutParams(-1, -2)
        groupParams.setMargins(0, ui.dp(8), 0, ui.dp(8))
        b.addView(mokugyoGroup, groupParams)

        val tempo = ui.slider(mokugyoGroup, "Mokugyo beats per minute", 10, 180, host.chantTempo) { progress ->
            host.chantTempo = progress
        }
        val rhythmActions = LinearLayout(host)
        rhythmActions.orientation = LinearLayout.HORIZONTAL
        val singleBeatBtn = ui.button("Single beat", Runnable { host.preview(3) })
        ui.setButtonIcon(singleBeatBtn, R.drawable.ic_meditation)
        val singleBeatParams = LinearLayout.LayoutParams(0, -2, 1f)
        singleBeatParams.setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6))
        rhythmActions.addView(singleBeatBtn, singleBeatParams)

        val auto = ui.button("Start rhythm", Runnable {})
        ui.setButtonIcon(auto, R.drawable.ic_play)
        val autoParams = LinearLayout.LayoutParams(0, -2, 1f)
        autoParams.setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6))
        rhythmActions.addView(auto, autoParams)
        mokugyoGroup.addView(rhythmActions)

        auto.setOnClickListener {
            if (host.chanting) {
                host.chanting = false
                host.handler.removeCallbacks(host.beat)
                auto.text = "Start rhythm"
                ui.setButtonIcon(auto, R.drawable.ic_play)
            } else {
                host.chantTempo = tempo.progress
                host.chanting = true
                auto.text = "Stop rhythm"
                ui.setButtonIcon(auto, R.drawable.ic_stop)
                host.handler.post(host.beat)
            }
        }
        val d = AlertDialog.Builder(host).setTitle(chant.optString("name")).setView(ui.scroll(b))
            .setPositiveButton("Close", null).create()
        d.setOnDismissListener {
            host.chanting = false
            host.handler.removeCallbacks(host.beat)
        }
        d.show()
    }

    companion object {
        internal const val CHANT_IMPORT = 13
        internal const val CHANT_EXPORT = 14
    }
}
