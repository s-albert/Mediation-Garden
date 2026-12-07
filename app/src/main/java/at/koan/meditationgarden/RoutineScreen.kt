package at.koan.meditationgarden

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.content.DialogInterface.OnShowListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import java.util.Locale

/**
 * Renders the Routines tab, edit routine dialog, and sequence builder dialog.
 */
class RoutineScreen(
    private val host: MainActivity,
    private val ui: UiHelpers,
    private val store: Store,
    private val sequenceAddon: SequenceAddon,
    private val content: LinearLayout
) {

    fun show() {
        ui.note(content, "Create a routine of each kind of your meditation")
        val actions = LinearLayout(host)
        actions.orientation = LinearLayout.HORIZONTAL
        val newRoutine = ui.button("New Routine...", Runnable { editRoutine(Routine(), true) })
        val deleteAll = ui.button("Delete all", Runnable {
            if (store.routines().isNotEmpty()) {
                AlertDialog.Builder(host).setTitle("Do you really want to delete all routines?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { _, _ ->
                            store.saveRoutines(emptyList())
                            host.show("Routines")
                        }).show()
            }
        })
        ui.topIconButtons(listOf(
            newRoutine to R.drawable.ic_add,
            deleteAll to R.drawable.ic_delete
        ))
        val routinesList = store.routines()
        deleteAll.isEnabled = routinesList.isNotEmpty()
        deleteAll.alpha = if (routinesList.isNotEmpty()) 1f else 0.5f

        val newParams = LinearLayout.LayoutParams(0, -2, 1f)
        newParams.setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6))
        actions.addView(newRoutine, newParams)
        val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
        deleteParams.setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6))
        actions.addView(deleteAll, deleteParams)
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))

        for (p in routinesList) {
            val b = ui.card(content)
            b.addView(ui.text(p.name, 21, UiHelpers.INK))
            b.addView(ui.text(description(p) + " · " + p.delaySeconds + " sec preparation", 15, UiHelpers.MUTED))
            val cardActions = LinearLayout(host)
            cardActions.orientation = LinearLayout.HORIZONTAL
            val startBtn = ui.button("Start", Runnable { host.start(mutableListOf(p)) })
            val startParams = LinearLayout.LayoutParams(0, -2, 1f)
            startParams.setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6))
            cardActions.addView(startBtn, startParams)

            val editBtn = ui.button("Edit", Runnable { editRoutine(p.copy(), false) })
            val editParams = LinearLayout.LayoutParams(0, -2, 1f)
            editParams.setMargins(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6))
            cardActions.addView(editBtn, editParams)

            val deleteBtn = ui.button("Delete", Runnable {
                AlertDialog.Builder(host).setTitle("Delete " + p.name + "?")
                    .setMessage("Recorded meditations will stay in the logbook.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { _, _ ->
                            val all = store.routines()
                            all.removeIf { x: Routine -> x.id == p.id }
                            store.saveRoutines(all)
                            host.show("Routines")
                        }).show()
            })
            val cardDeleteParams = LinearLayout.LayoutParams(0, -2, 1f)
            cardDeleteParams.setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6))
            cardActions.addView(deleteBtn, cardDeleteParams)

            ui.iconOnlyButtons(listOf(
                startBtn to R.drawable.ic_play,
                editBtn to R.drawable.ic_edit,
                deleteBtn to R.drawable.ic_delete
            ))
            b.addView(cardActions, LinearLayout.LayoutParams(-1, -2))
        }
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

    fun editRoutine(p: Routine, isNew: Boolean) {
        host.editing = p
        val b = ui.form()
        val name = ui.field(b, "Routine name", p.name, InputType.TYPE_CLASS_TEXT)

        val durationGroup = LinearLayout(host)
        durationGroup.orientation = LinearLayout.VERTICAL
        durationGroup.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        durationGroup.background = ui.panel(UiHelpers.CARD)
        val groupParams = LinearLayout.LayoutParams(-1, -2)
        groupParams.setMargins(0, ui.dp(8), 0, ui.dp(8))
        b.addView(durationGroup, groupParams)

        val mode = ui.select(durationGroup, "Meditation mode", Routine.MODES, p.mode)

        val minutesLabel = ui.text("Duration in minutes (1–1200)", 14, UiHelpers.MUTED)
        durationGroup.addView(minutesLabel)
        val minutes = EditText(host)
        minutes.setTextColor(UiHelpers.INK)
        minutes.setText(p.minutes.toString())
        minutes.inputType = InputType.TYPE_CLASS_NUMBER
        minutes.isSingleLine = true
        durationGroup.addView(minutes)

        val until = ui.button(
            String.format(
                Locale.getDefault(),
                "Until %02d:%02d",
                p.untilHour,
                p.untilMinute
            ), Runnable {})
        until.setOnClickListener {
            TimePickerDialog(host, { _, h, m ->
                p.untilHour = h
                p.untilMinute = m
                until.text = String.format(Locale.getDefault(), "Until %02d:%02d", h, m)
            }, p.untilHour, p.untilMinute, true).show()
        }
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

        val delay = ui.number(b, "Preparation in seconds (0–600)", p.delaySeconds)

        val startGroup = LinearLayout(host)
        startGroup.orientation = LinearLayout.VERTICAL
        startGroup.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        startGroup.background = ui.panel(UiHelpers.CARD)
        val startGroupParams = LinearLayout.LayoutParams(-1, -2)
        startGroupParams.setMargins(0, ui.dp(8), 0, ui.dp(8))
        b.addView(startGroup, startGroupParams)

        val startSound = ui.select(startGroup, "Start signal", Routine.SOUNDS, p.startSound)
        val startCount = ui.number(startGroup, "Number of start strikes (0–10)", p.startCount)

        val endGroup = LinearLayout(host)
        endGroup.orientation = LinearLayout.VERTICAL
        endGroup.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        endGroup.background = ui.panel(UiHelpers.CARD)
        val endGroupParams = LinearLayout.LayoutParams(-1, -2)
        endGroupParams.setMargins(0, ui.dp(8), 0, ui.dp(8))
        b.addView(endGroup, endGroupParams)

        val endSound = ui.select(endGroup, "End signal", Routine.SOUNDS, p.endSound)
        val endCount = ui.number(endGroup, "Number of end strikes (0–10)", p.endCount)

        val intervalGroup = LinearLayout(host)
        intervalGroup.orientation = LinearLayout.VERTICAL
        intervalGroup.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        intervalGroup.background = ui.panel(UiHelpers.CARD)
        val intervalGroupParams = LinearLayout.LayoutParams(-1, -2)
        intervalGroupParams.setMargins(0, ui.dp(8), 0, ui.dp(8))
        b.addView(intervalGroup, intervalGroupParams)

        val interval = ui.number(intervalGroup, "Interval signal in minutes (1–300)", p.intervalMinutes)
        val intervalSound = ui.select(intervalGroup, "Interval signal", Routine.SOUNDS, p.intervalSound)
        val intervalCount = ui.number(intervalGroup, "Number of interval strikes (0-10)", p.intervalCount)

        val sound = ui.check(b, "Enable sounds", p.sound)
        val vibration = ui.check(b, "Vibrate on signals", p.vibration)
        val shake = ui.check(b, "Shake to play mokugyo", p.shake)

        val backgroundAudioGroup = LinearLayout(host)
        backgroundAudioGroup.orientation = LinearLayout.VERTICAL
        backgroundAudioGroup.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        backgroundAudioGroup.background = ui.panel(UiHelpers.CARD)
        val backgroundAudioGroupParams = LinearLayout.LayoutParams(-1, -2)
        backgroundAudioGroupParams.setMargins(0, ui.dp(8), 0, ui.dp(8))
        b.addView(backgroundAudioGroup, backgroundAudioGroupParams)
        backgroundAudioGroup.addView(ui.text("Background audio", 16, UiHelpers.INK))

        val volume = ui.slider(backgroundAudioGroup, "Volume", 0, 100, p.volume)
        val loop = ui.check(backgroundAudioGroup, "Repeat background audio", p.loop)
        val hasAudio = p.audio.trim().isNotEmpty()
        val audio = ui.text(
            host.getAudioFileName(p.audio),
            14,
            UiHelpers.MUTED
        )
        backgroundAudioGroup.addView(audio)
        val collect = Runnable {
            p.name = name.text.toString().trim { it <= ' ' }
            require(!(p.name.isEmpty() || p.name.length > 200)) { "Enter a name of 1–200 characters." }
            p.mode = mode.selectedItemPosition
            p.minutes = if (p.mode == 0) ui.read(minutes, 1, 1200, "Duration") else (minutes.text.toString().toIntOrNull() ?: p.minutes)
            p.delaySeconds = ui.read(delay, 0, 600, "Preparation")
            p.intervalMinutes = ui.read(interval, 1, 300, "Interval")
            p.startSound = startSound.selectedItemPosition
            p.endSound = endSound.selectedItemPosition
            p.intervalSound = intervalSound.selectedItemPosition
            p.startCount = ui.read(startCount, 0, 10, "Start strikes")
            p.endCount = ui.read(endCount, 0, 10, "End strikes")
            p.intervalCount = ui.read(intervalCount, 0, 10, "Interval strikes")
            p.volume = volume.progress
            p.sound = sound.isChecked
            p.vibration = vibration.isChecked
            p.shake = shake.isChecked
            p.loop = loop.isChecked
        }
        val dialog =
            AlertDialog.Builder(host).setTitle(if (isNew) "New Routine" else "Edit routine")
                .setView(ui.scroll(b))
                .setNegativeButton(
                    "Cancel",
                    DialogInterface.OnClickListener { _, _ ->
                        host.editing = null
                    }).setPositiveButton("Save", null).create()
        val audioActions = LinearLayout(host)
        audioActions.orientation = LinearLayout.HORIZONTAL

        val chooseAudioButton = ui.button("Select...", Runnable {
            try {
                collect.run()
                dialog.dismiss()
                host.openDocument(AUDIO, "audio/*")
            } catch (e: Exception) {
                host.toast(e.message)
            }
        })
        ui.setButtonIcon(chooseAudioButton, R.drawable.ic_edit)

        val removeAudioButton = ui.button("Remove", Runnable {})
        ui.setButtonIcon(removeAudioButton, R.drawable.ic_delete)
        removeAudioButton.setOnClickListener {
            p.audio = ""
            audio.text = host.getAudioFileName(p.audio)
            removeAudioButton.isEnabled = false
            removeAudioButton.alpha = 0.5f
        }
        removeAudioButton.isEnabled = hasAudio
        removeAudioButton.alpha = if (hasAudio) 1f else 0.5f

        audioActions.addView(chooseAudioButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6)) })
        audioActions.addView(removeAudioButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6)) })
        backgroundAudioGroup.addView(audioActions)
        dialog.setOnShowListener(OnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    collect.run()
                    val all = store.routines()
                    all.removeIf { x: Routine -> x.id == p.id }
                    all.add(p.copy())
                    store.saveRoutines(all)
                    host.editing = null
                    dialog.dismiss()
                    host.show("Routines")
                } catch (e: Exception) {
                    host.toast(e.message)
                }
            }
        })
        dialog.show()
    }

    fun sequence() {
        sequenceAddon.open { sequenceBuilder() }
    }

    fun sequenceBuilder() {
        val available: MutableList<Routine> = ArrayList()
        for (p in store.routines()) if (p.mode == 0) available.add(p)
        if (available.isEmpty()) {
            host.message(
                "Create a meditation routine first",
                "Sequences combine saved meditation routines in the order you choose. Use the 'Routine' button."
            )
            return
        }
        val b = ui.form()
        val chosen: MutableList<Routine> = ArrayList(store.sequence())

        val stepsContainer = LinearLayout(host)
        stepsContainer.orientation = LinearLayout.VERTICAL

        lateinit var redraw: Runnable

        val clearBtn = ui.button("Clear the whole sequence", Runnable {
            if (chosen.isNotEmpty()) {
                AlertDialog.Builder(host).setTitle("Are you sure to clear the whole sequence?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Clear",
                        DialogInterface.OnClickListener { _, _ ->
                            chosen.clear()
                            store.saveSequence(chosen)
                            redraw.run()
                        }).show()
            }
        })
        ui.setButtonIcon(clearBtn, R.drawable.ic_delete)

        redraw = Runnable {
            stepsContainer.removeAllViews()
            if (chosen.isEmpty()) {
                val emptyText = ui.text("No routine steps yet", 16, UiHelpers.INK)
                stepsContainer.addView(emptyText)
            } else {
                for (i in chosen.indices) {
                    if (i == chosen.size - 1) {
                        val row = LinearLayout(host)
                        row.orientation = LinearLayout.HORIZONTAL
                        row.gravity = Gravity.CENTER_VERTICAL

                        val stepText = ui.text("${i + 1}. ${chosen[i].name}", 16, UiHelpers.INK)
                        val textParams = LinearLayout.LayoutParams(0, -2, 1f)
                        row.addView(stepText, textParams)

                        val removeBtn = ui.button("", Runnable {
                            if (chosen.isNotEmpty()) {
                                chosen.removeAt(chosen.size - 1)
                                store.saveSequence(chosen)
                                redraw.run()
                            }
                        })
                        val removeIcon = host.getDrawable(R.drawable.ic_delete)!!.mutate()
                        removeIcon.setTintList(removeBtn.textColors)
                        removeIcon.setBounds(0, 0, ui.dp(24), ui.dp(24))
                        removeBtn.contentDescription = "Remove the last routine"
                        removeBtn.tooltipText = removeBtn.contentDescription
                        removeBtn.text = ""
                        removeBtn.textSize = 0f
                        removeBtn.includeFontPadding = false
                        removeBtn.gravity = Gravity.CENTER
                        removeBtn.setCompoundDrawablesRelative(null, removeIcon, null, null)
                        removeBtn.compoundDrawablePadding = 0
                        removeBtn.setPaddingRelative(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))

                        val removeParams = LinearLayout.LayoutParams(-2, -2)
                        removeParams.setMargins(ui.dp(8), 0, 0, 0)
                        row.addView(removeBtn, removeParams)

                        stepsContainer.addView(row)
                    } else {
                        val stepText = ui.text("${i + 1}. ${chosen[i].name}", 16, UiHelpers.INK)
                        stepsContainer.addView(stepText)
                    }
                }
            }
            clearBtn.isEnabled = chosen.isNotEmpty()
            clearBtn.alpha = if (chosen.isEmpty()) 0.5f else 1f
        }

        val addRow = LinearLayout(host)
        addRow.orientation = LinearLayout.HORIZONTAL

        val picker = Spinner(host)
        picker.adapter = ArrayAdapter<Routine>(
            host,
            android.R.layout.simple_spinner_dropdown_item,
            available
        )
        val pickerParams = LinearLayout.LayoutParams(0, -2, 1f)
        pickerParams.setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6))
        addRow.addView(picker, pickerParams)

        val addBtn = ui.button("Add a routine", Runnable {
            if (chosen.size >= 20) {
                host.toast("A sequence can contain up to 20 steps.")
                return@Runnable
            }
            chosen.add(available[picker.selectedItemPosition].copy())
            store.saveSequence(chosen)
            redraw.run()
        })
        val icon = host.getDrawable(R.drawable.ic_add)!!.mutate()
        icon.setTintList(addBtn.textColors)
        icon.setBounds(0, 0, ui.dp(24), ui.dp(24))
        addBtn.contentDescription = "Add a routine"
        addBtn.tooltipText = addBtn.contentDescription
        addBtn.text = ""
        addBtn.textSize = 0f
        addBtn.includeFontPadding = false
        addBtn.gravity = Gravity.CENTER
        addBtn.setCompoundDrawablesRelative(null, icon, null, null)
        addBtn.compoundDrawablePadding = 0
        addBtn.setPaddingRelative(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))

        val addParams = LinearLayout.LayoutParams(-2, -2)
        addParams.setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6))
        addRow.addView(addBtn, addParams)

        b.addView(addRow)

        val stepsGroup = LinearLayout(host)
        stepsGroup.orientation = LinearLayout.VERTICAL
        stepsGroup.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        stepsGroup.background = ui.panel(UiHelpers.CARD)
        val stepsGroupParams = LinearLayout.LayoutParams(-1, -2)
        stepsGroupParams.setMargins(0, ui.dp(8), 0, ui.dp(8))
        stepsGroup.addView(ui.text("Routine steps:", 16, UiHelpers.INK))
        stepsGroup.addView(stepsContainer, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, ui.dp(4), 0, ui.dp(8)) })
        stepsGroup.addView(clearBtn, LinearLayout.LayoutParams(-1, -2))
        b.addView(stepsGroup, stepsGroupParams)

        redraw.run()

        val d = AlertDialog.Builder(host).setTitle("Sequence").setView(ui.scroll(b))
            .setNegativeButton("Back", null).setPositiveButton("Start", null).create()
        d.setOnShowListener(OnShowListener {
            ui.setButtonIcon(d.getButton(AlertDialog.BUTTON_NEGATIVE), R.drawable.ic_arrow_back)
            ui.setButtonIcon(d.getButton(AlertDialog.BUTTON_POSITIVE), R.drawable.ic_play)
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (chosen.isEmpty()) {
                    host.toast("Add a step first.")
                    return@setOnClickListener
                }
                store.saveSequence(chosen)
                host.start(chosen)
                d.dismiss()
            }
        })
        d.show()
    }

    companion object {
        internal const val AUDIO = 12
    }
}
