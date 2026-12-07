package at.koan.meditationgarden

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import java.time.LocalDate

/**
 * Renders the Settings / Backup tab and AI API key settings dialogs.
 */
class SettingsScreen(
    private val host: MainActivity,
    private val ui: UiHelpers,
    private val store: Store,
    private val content: LinearLayout
) {

    fun show() {
        ui.title(content, "Keep your practice settings")
        ui.note(content, "Export routines, chants and your logbook as one JSON backup file. Restore merges adds the backup but keeps existing entries.")
        val exportBackup = ui.button(
            "Export Backup",
            Runnable {
                host.createDocument(
                    EXPORT,
                    "application/json",
                    "MeditationGarden-" + LocalDate.now() + ".json"
                )
            })
        val restoreBackup = ui.button("Restore Backup", Runnable {
            val s = MeditationService.current
            if (s != null) {
                host.toast("End the session before restoring a backup.")
                return@Runnable
            }
            host.openDocument(IMPORT, "*/*")
        })
        val actions = LinearLayout(host)
        actions.orientation = LinearLayout.HORIZONTAL
        for ((index, action) in listOf(
            exportBackup to R.drawable.ic_export,
            restoreBackup to R.drawable.ic_import
        ).withIndex()) {
            val (actionButton, iconRes) = action
            val icon = host.getDrawable(iconRes)!!.mutate()
            icon.setTintList(actionButton.textColors)
            icon.setBounds(0, 0, ui.dp(24), ui.dp(24))
            actionButton.setCompoundDrawablesRelative(null, icon, null, null)
            actionButton.compoundDrawablePadding = ui.dp(4)
            actionButton.setPaddingRelative(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            val params = LinearLayout.LayoutParams(0, -2, 1f)
            params.setMargins(
                if (index == 0) 0 else ui.dp(4), ui.dp(6),
                if (index == 0) ui.dp(4) else 0, ui.dp(6)
            )
            actions.addView(actionButton, params)
        }
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))
        ui.note(content, "The system file picker can save to OneDrive, Google Drive, or another installed document provider. Background audio files must be selected again on a new device.")

        val aiCard = ui.card(content)
        aiCard.addView(ui.text("AI Provider & API Keys", 18, UiHelpers.INK))

        val secureStore = SecureKeyStore(host)
        val selectedProvider = secureStore.getSelectedProvider()

        val providerGroup = RadioGroup(host)
        providerGroup.orientation = RadioGroup.HORIZONTAL

        val geminiRadio = RadioButton(host).apply {
            text = "Gemini AI"
            isChecked = selectedProvider == SecureKeyStore.PROVIDER_GEMINI
            setPadding(0, 0, ui.dp(16), 0)
        }
        val openAiRadio = RadioButton(host).apply {
            text = "OpenAI"
            isChecked = selectedProvider == SecureKeyStore.PROVIDER_OPENAI
        }
        providerGroup.addView(geminiRadio)
        providerGroup.addView(openAiRadio)
        aiCard.addView(providerGroup, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, ui.dp(6), 0, ui.dp(8)) })

        providerGroup.setOnCheckedChangeListener { _, checkedId ->
            val newProvider = if (checkedId == openAiRadio.id) SecureKeyStore.PROVIDER_OPENAI else SecureKeyStore.PROVIDER_GEMINI
            secureStore.setSelectedProvider(newProvider)
            val name = if (newProvider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini AI"
            host.toast("Active AI Provider: $name")
        }

        // 1. Gemini Section
        aiCard.addView(ui.text("Gemini API Key", 15, UiHelpers.INK))
        val geminiKeyStatusText = ui.text(
            if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)) "Configured: " + secureStore.getMaskedApiKey(SecureKeyStore.PROVIDER_GEMINI)
            else "No Gemini API key configured",
            14,
            UiHelpers.MUTED
        )
        aiCard.addView(geminiKeyStatusText)

        val geminiActions = LinearLayout(host)
        geminiActions.orientation = LinearLayout.HORIZONTAL

        val setGeminiKeyBtn = ui.button(if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)) "Change Gemini Key" else "Set Gemini Key", Runnable {
            showSetApiKeyDialog(secureStore, SecureKeyStore.PROVIDER_GEMINI, geminiKeyStatusText)
        })
        ui.setButtonIcon(setGeminiKeyBtn, R.drawable.ic_edit)

        val removeGeminiKeyBtn = ui.button("Remove Gemini Key", Runnable {
            secureStore.removeApiKey(SecureKeyStore.PROVIDER_GEMINI)
            geminiKeyStatusText.text = "No Gemini API key configured"
            host.toast("Gemini API key removed.")
            host.show("Settings")
        })
        ui.setButtonIcon(removeGeminiKeyBtn, R.drawable.ic_delete)
        removeGeminiKeyBtn.isEnabled = secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)
        removeGeminiKeyBtn.alpha = if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_GEMINI)) 1f else 0.5f

        geminiActions.addView(setGeminiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6)) })
        geminiActions.addView(removeGeminiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6)) })
        aiCard.addView(geminiActions)

        // 2. OpenAI Section
        val openAiTitle = ui.text("OpenAI API Key", 15, UiHelpers.INK)
        openAiTitle.setPadding(0, ui.dp(8), 0, 0)
        aiCard.addView(openAiTitle)

        val openAiKeyStatusText = ui.text(
            if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)) "Configured: " + secureStore.getMaskedApiKey(SecureKeyStore.PROVIDER_OPENAI)
            else "No OpenAI API key configured",
            14,
            UiHelpers.MUTED
        )
        aiCard.addView(openAiKeyStatusText)

        val openAiActions = LinearLayout(host)
        openAiActions.orientation = LinearLayout.HORIZONTAL

        val setOpenAiKeyBtn = ui.button(if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)) "Change OpenAI Key" else "Set OpenAI Key", Runnable {
            showSetApiKeyDialog(secureStore, SecureKeyStore.PROVIDER_OPENAI, openAiKeyStatusText)
        })
        ui.setButtonIcon(setOpenAiKeyBtn, R.drawable.ic_edit)

        val removeOpenAiKeyBtn = ui.button("Remove OpenAI Key", Runnable {
            secureStore.removeApiKey(SecureKeyStore.PROVIDER_OPENAI)
            openAiKeyStatusText.text = "No OpenAI API key configured"
            host.toast("OpenAI API key removed.")
            host.show("Settings")
        })
        ui.setButtonIcon(removeOpenAiKeyBtn, R.drawable.ic_delete)
        removeOpenAiKeyBtn.isEnabled = secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)
        removeOpenAiKeyBtn.alpha = if (secureStore.hasApiKey(SecureKeyStore.PROVIDER_OPENAI)) 1f else 0.5f

        openAiActions.addView(setOpenAiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6)) })
        openAiActions.addView(removeOpenAiKeyBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6)) })
        aiCard.addView(openAiActions)

        ui.command(content, "About Meditation Garden", Runnable {
            AlertDialog.Builder(host)
                .setTitle("Meditation Garden")
                .setIcon(host.applicationInfo.icon)
                .setMessage("Version 1.0.0")
                .setPositiveButton("OK", null)
                .setNeutralButton("Support or App Rating") { _, _ ->
                    try {
                        host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${host.packageName}")))
                    } catch (_: ActivityNotFoundException) {
                        host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${host.packageName}")))
                    }
                }
                .show()
        })
    }

    private fun showSetApiKeyDialog(secureStore: SecureKeyStore, provider: String, keyStatusText: TextView) {
        val providerName = if (provider == SecureKeyStore.PROVIDER_OPENAI) "OpenAI" else "Gemini"
        val form = ui.form()
        val keyField = ui.field(form, "$providerName API Key", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val dialog = AlertDialog.Builder(host)
            .setTitle("Set $providerName API Key")
            .setView(ui.scroll(form))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val input = keyField.text.toString()
                try {
                    secureStore.saveApiKey(provider, input)
                    keyStatusText.text = "Configured: " + secureStore.getMaskedApiKey(provider)
                    host.toast("$providerName API key saved securely.")
                    dialog.dismiss()
                    host.show("Settings")
                } catch (e: IllegalArgumentException) {
                    host.toast(e.message ?: "Invalid API key")
                } catch (e: Exception) {
                    host.toast("Could not save API key securely: " + e.message)
                }
            }
        }
        dialog.show()
    }

    companion object {
        internal const val EXPORT = 10
        internal const val IMPORT = 11
    }
}
