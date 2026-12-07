package at.koan.meditationgarden

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.content.DialogInterface.OnShowListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Renders the Logbook tab contents and the manual-log dialog.
 */
class LogbookScreen(
    private val host: MainActivity,
    private val ui: UiHelpers,
    private val store: Store,
    private val content: LinearLayout
) {

    @Throws(JSONException::class)
    fun show() {
        ui.note(content, "Your practice, remembered:")
        val a = store.logs()
        var total: Long = 0
        var today: Long = 0
        var week: Long = 0
        val date = LocalDate.now()
        val practiced: MutableSet<LocalDate?> = HashSet()
        val daily: MutableMap<LocalDate?, Long?> = HashMap()
        for (i in 0..<a.length()) {
            val e = a.getJSONObject(i)
            val duration = e.getLong("duration")
            total += duration
            val day = Instant.ofEpochMilli(e.getLong("start")).atZone(ZoneId.systemDefault())
                .toLocalDate()
            practiced.add(day)
            val prev = daily[day]
            daily[day] = (prev ?: 0L) + duration
            if (day == date) today += duration
            if (!day.isBefore(date.minusDays(6)) && !day.isAfter(date)) week += duration
        }
        var streak = 0
        var cursor = if (practiced.contains(date)) date else date.minusDays(1)
        while (practiced.contains(cursor)) {
            streak++
            cursor = cursor.minusDays(1)
        }
        val stats = ui.card(content)
        stats.addView(
            ui.text(
                "Today: " + today / 60000 + " min     Last 7 days: " + week / 60000 + " min",
                17, UiHelpers.INK
            )
        )
        stats.addView(
            ui.text(
                a.length().toString() + "x | " + total / 60000 + " min total | " + streak + " days non-stop",
                15, UiHelpers.MUTED
            )
        )
        var maximum: Long = 60000
        for (i in 0..6) {
            val v = daily[date.minusDays(i.toLong())]
            if (v != null) maximum = maxOf(maximum, v)
        }
        for (i in 6 downTo 0) {
            val day = date.minusDays(i.toLong())
            val v = daily[day]
            val amount = v ?: 0L
            val row = LinearLayout(host)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL

            val label = ui.text(day.dayOfWeek.toString().substring(0, 3), 10, UiHelpers.MUTED)
            label.setPadding(0, 0, 0, 0)
            label.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            label.includeFontPadding = false
            row.addView(label, LinearLayout.LayoutParams(ui.dp(42), ui.dp(28)))

            val track = LinearLayout(host)
            track.orientation = LinearLayout.HORIZONTAL
            track.gravity = Gravity.CENTER_VERTICAL
            val bar = View(host)
            bar.background = ui.panel(UiHelpers.ACCENT)
            track.addView(bar, LinearLayout.LayoutParams(0, ui.dp(8), amount.toFloat() / maximum))
            track.addView(
                View(host),
                LinearLayout.LayoutParams(0, ui.dp(8), 1f - amount.toFloat() / maximum)
            )
            row.addView(track, LinearLayout.LayoutParams(0, ui.dp(28), 1f))

            val amountLabel = ui.text((amount / 60000).toString() + " min", 12, UiHelpers.MUTED)
            amountLabel.setPadding(ui.dp(6), 0, 0, 0)
            amountLabel.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            amountLabel.includeFontPadding = false
            row.addView(amountLabel, LinearLayout.LayoutParams(ui.dp(60), ui.dp(28)))
            stats.addView(row)
        }
        val actions = LinearLayout(host)
        actions.orientation = LinearLayout.HORIZONTAL
        val addMeditation = ui.button("Meditation", Runnable { manualLog() })
        val deleteAll = ui.button("Delete all", Runnable {
            if (store.logs().length() > 0) {
                AlertDialog.Builder(host).setTitle("Do you really want to delete all meditation entries?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        DialogInterface.OnClickListener { _, _ ->
                            store.saveLogs(JSONArray())
                            host.show("Logbook")
                        }).show()
            }
        })
        ui.setButtonIcon(addMeditation, R.drawable.ic_add)
        ui.setButtonIcon(deleteAll, R.drawable.ic_delete)
        deleteAll.isEnabled = a.length() > 0
        deleteAll.alpha = if (a.length() > 0) 1f else 0.5f

        val addParams = LinearLayout.LayoutParams(0, -2, 1f)
        addParams.setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6))
        actions.addView(addMeditation, addParams)
        val deleteParams = LinearLayout.LayoutParams(0, -2, 1f)
        deleteParams.setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6))
        actions.addView(deleteAll, deleteParams)
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))

        val allLogs = (0 until a.length())
            .mapNotNull { a.optJSONObject(it) }
            .sortedByDescending { it.optLong("start") }

        val recordedDates = allLogs
            .map { e ->
                Instant.ofEpochMilli(e.optLong("start"))
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
            }
            .distinct()
            .sorted()

        var selectedDate = selectedDateFilter ?: (recordedDates.lastOrNull() ?: LocalDate.now())

        lateinit var renderEntries: () -> Unit

        val filterRow = LinearLayout(host)
        filterRow.orientation = LinearLayout.HORIZONTAL
        filterRow.gravity = Gravity.CENTER_VERTICAL

        val prevDayBtn = ui.button("<", Runnable {
            val prevDate = recordedDates.lastOrNull { it < selectedDate }
            if (prevDate != null) {
                selectedDate = prevDate
                selectedDateFilter = selectedDate
                renderEntries()
            }
        })

        val datePickerBtn = ui.button("", Runnable {})
        ui.setButtonIcon(datePickerBtn, R.drawable.ic_calendar)

        val nextDayBtn = ui.button(">", Runnable {
            val nextDate = recordedDates.firstOrNull { it > selectedDate }
            if (nextDate != null) {
                selectedDate = nextDate
                selectedDateFilter = selectedDate
                renderEntries()
            }
        })

        val prevParams = LinearLayout.LayoutParams(ui.dp(48), -2)
        prevParams.setMargins(0, ui.dp(6), ui.dp(2), ui.dp(6))
        filterRow.addView(prevDayBtn, prevParams)

        val dateParams = LinearLayout.LayoutParams(0, -2, 1f)
        dateParams.setMargins(ui.dp(2), ui.dp(6), ui.dp(2), ui.dp(6))
        filterRow.addView(datePickerBtn, dateParams)

        val nextParams = LinearLayout.LayoutParams(ui.dp(48), -2)
        nextParams.setMargins(ui.dp(2), ui.dp(6), 0, ui.dp(6))
        filterRow.addView(nextDayBtn, nextParams)

        content.addView(filterRow, LinearLayout.LayoutParams(-1, -2))

        val entriesContainer = LinearLayout(host)
        entriesContainer.orientation = LinearLayout.VERTICAL
        content.addView(entriesContainer, LinearLayout.LayoutParams(-1, -2))

        renderEntries = {
            entriesContainer.removeAllViews()

            val prevDate = recordedDates.lastOrNull { it < selectedDate }
            val nextDate = recordedDates.firstOrNull { it > selectedDate }

            prevDayBtn.isEnabled = (prevDate != null)
            prevDayBtn.alpha = if (prevDate != null) 1f else 0.5f

            nextDayBtn.isEnabled = (nextDate != null)
            nextDayBtn.alpha = if (nextDate != null) 1f else 0.5f

            val filtered = allLogs.filter { e ->
                val day = Instant.ofEpochMilli(e.optLong("start"))
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                day == selectedDate
            }

            datePickerBtn.text = selectedDate.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy"))

            if (filtered.isEmpty()) {
                ui.note(entriesContainer, "No meditation entries for ${selectedDate.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}.")
            } else {
                for (e in filtered) {
                    val b = ui.card(entriesContainer)
                    b.addView(ui.text(e.optString("name"), 20, UiHelpers.INK))
                    val `when` = Instant.ofEpochMilli(e.optLong("start"))
                        .atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy · HH:mm"))
                    b.addView(
                        ui.text(
                            `when` + "\n" + MeditationService.format(e.optLong("duration")) + " · " + (if (e.optBoolean("completed")) "Completed" else "Ended early / open end"),
                            15, UiHelpers.MUTED
                        )
                    )
                    if (e.optString("notes").isNotEmpty()) b.addView(ui.text(e.optString("notes"), 16, UiHelpers.INK))
                    val notesBtn = ui.button("Notes", Runnable {
                        val form = ui.form()
                        val notes = ui.field(
                            form, "Notes", e.optString("notes"),
                            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        )
                        AlertDialog.Builder(host).setTitle("Meditation session notes").setView(ui.scroll(form))
                            .setNegativeButton("Cancel", null).setPositiveButton(
                                "Save",
                                DialogInterface.OnClickListener { _, _ ->
                                    try {
                                        val fresh = store.logs()
                                        for (k in 0..<fresh.length()) if (fresh.getJSONObject(k)
                                                .getString("id") == e.getString("id")
                                        ) fresh.getJSONObject(k).put("notes", notes.text.toString())
                                        store.saveLogs(fresh)
                                        host.show("Logbook")
                                    } catch (ex: Exception) {
                                        host.toast(ex.message)
                                    }
                                }).show()
                    })
                    val entryActions = LinearLayout(host)
                    entryActions.orientation = LinearLayout.HORIZONTAL
                    val notesParams = LinearLayout.LayoutParams(0, -2, 1f)
                    notesParams.setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6))
                    entryActions.addView(notesBtn, notesParams)

                    val deleteBtn = ui.button("Delete", Runnable {
                        AlertDialog.Builder(host).setTitle("Delete this meditation entry?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton(
                                "Delete",
                                DialogInterface.OnClickListener { _, _ ->
                                    host.remove("log", e.optString("id"))
                                    host.show("Logbook")
                                }).show()
                    })
                    val entryDeleteParams = LinearLayout.LayoutParams(0, -2, 1f)
                    entryDeleteParams.setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6))
                    entryActions.addView(deleteBtn, entryDeleteParams)
                    ui.iconOnlyButtons(listOf(notesBtn to R.drawable.ic_edit, deleteBtn to R.drawable.ic_delete))
                    b.addView(entryActions, LinearLayout.LayoutParams(-1, -2))
                }
            }
        }

        datePickerBtn.setOnClickListener {
            DatePickerDialog(host, { _, y, m, d ->
                selectedDate = LocalDate.of(y, m + 1, d)
                selectedDateFilter = selectedDate
                renderEntries()
            }, selectedDate.year, selectedDate.monthValue - 1, selectedDate.dayOfMonth).show()
        }

        renderEntries()
    }

    private fun manualLog() {
        val b = ui.form()
        val name = ui.field(b, "Routine name", "Meditation", InputType.TYPE_CLASS_TEXT)
        val minutes = ui.number(b, "Minutes (1–1200)", 30)
        val date = arrayOf<LocalDateTime?>(LocalDateTime.now().withSecond(0).withNano(0))
        val pick = ui.button(date[0].toString(), Runnable {})
        ui.setButtonIcon(pick, R.drawable.ic_tune)
        pick.setOnClickListener {
            DatePickerDialog(host, { _, y, m, d ->
                val selected = LocalDate.of(y, m + 1, d)
                TimePickerDialog(host, { _, h, min ->
                    date[0] = selected.atTime(h, min)
                    pick.text = date[0].toString()
                }, date[0]!!.hour, date[0]!!.minute, true).show()
            }, date[0]!!.year, date[0]!!.monthValue - 1, date[0]!!.dayOfMonth).show()
        }
        b.addView(pick)
        val dialog = AlertDialog.Builder(host).setTitle("Meditation post-recording").setView(ui.scroll(b))
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.setOnShowListener(OnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val duration = ui.read(minutes, 1, 1200, "Minutes") * 60000L
                    val start = date[0]!!.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    require(start <= System.currentTimeMillis()) { "Choose a date in the past." }
                    require(name.text.toString().trim { it <= ' ' }.isNotEmpty()) { "Enter a practice name." }
                    store.addLog(name.text.toString().trim { it <= ' ' }, start, duration, true)
                    selectedDateFilter = date[0]!!.toLocalDate()
                    dialog.dismiss()
                    host.show("Logbook")
                    host.checkAndPromptRating()
                } catch (e: Exception) {
                    host.toast(e.message)
                }
            }
        })
        dialog.show()
    }

    companion object {
        private var selectedDateFilter: LocalDate? = null
    }
}
