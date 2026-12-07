package at.koan.meditationgarden

import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar

/**
 * Renders the Timer tab contents.
 */
class TimerScreen(
    private val host: MainActivity,
    private val ui: UiHelpers,
    private val store: Store,
    private val content: LinearLayout
) {

    fun show() {
        val box = ui.card(content)
        val status = ui.text("Inactive", 15, UiHelpers.MUTED)
        host.status = status
        box.addView(status)

        val progressBar = ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal)
        progressBar.max = 1000
        progressBar.progress = 0
        host.progressBar = progressBar
        val pParams = LinearLayout.LayoutParams(-1, ui.dp(10))
        pParams.setMargins(0, ui.dp(4), 0, ui.dp(12))
        box.addView(progressBar, pParams)

        val timer = ui.text("-00:00", 46, UiHelpers.INK)
        timer.typeface = Typeface.MONOSPACE
        timer.gravity = Gravity.CENTER
        host.timer = timer
        box.addView(timer)

        val controls = LinearLayout(host)
        val pause = ui.button("Start", Runnable {
            val s = MeditationService.current
            if (s == null || !s.active()) {
                val list = store.routines()
                if (list.isEmpty()) {
                    host.toast("Create a routine in Routines first.")
                } else {
                    val idx = host.routineSpinner?.selectedItemPosition ?: 0
                    val selectedIndex = if (idx in list.indices) idx else 0
                    host.start(mutableListOf(list[selectedIndex]))
                }
            } else {
                host.control(MeditationService.PAUSE)
            }
        })
        host.pause = pause

        val stop = ui.button("Stop & Save", Runnable {
            AlertDialog.Builder(host).setTitle("End this practice?")
                .setMessage("Time already meditated will be saved to your logbook.")
                .setNegativeButton("Continue", null).setPositiveButton(
                    "End",
                    DialogInterface.OnClickListener { _, _ ->
                        host.control(MeditationService.STOP)
                    }).show()
        })
        host.stop = stop

        val sessionActive = MeditationService.current?.active() == true
        pause.isEnabled = true
        stop.isEnabled = sessionActive
        pause.alpha = 1f
        stop.alpha = if (sessionActive) 1f else 0.5f

        val pauseParams = LinearLayout.LayoutParams(0, -2, 1f)
        pauseParams.setMargins(0, ui.dp(6), ui.dp(4), ui.dp(6))
        controls.addView(pause, pauseParams)
        val stopParams = LinearLayout.LayoutParams(0, -2, 1f)
        stopParams.setMargins(ui.dp(4), ui.dp(6), 0, ui.dp(6))
        controls.addView(stop, stopParams)

        ui.setButtonIcon(pause, R.drawable.ic_play)
        ui.setButtonIcon(stop, R.drawable.ic_stop)
        box.addView(controls)

        val routinesCard = ui.card(content)
        host.routinesCard = routinesCard
        routinesCard.visibility = if (MeditationService.current == null) View.VISIBLE else View.GONE
        routinesCard.addView(ui.text("Select Meditation Routine", 18, UiHelpers.INK))

        val routinesList = store.routines()
        if (routinesList.isEmpty()) {
            routinesCard.addView(ui.text("Create your first routine in Routines.", 15, UiHelpers.MUTED))
        } else {
            val routineNames = Array(routinesList.size) { i -> routinesList[i].name }
            val routineSpinner = ui.select(routinesCard, null, routineNames, 0)
            host.routineSpinner = routineSpinner
        }

        val sequenceButton = ui.button("Build / Start a Sequence", Runnable { host.sequence() })
        ui.setButtonIcon(sequenceButton, R.drawable.ic_sequence)
        val sequenceParams = LinearLayout.LayoutParams(-1, -2)
        sequenceParams.setMargins(0, ui.dp(6), 0, ui.dp(6))
        routinesCard.addView(sequenceButton, sequenceParams)

        val bells = ui.card(content)
        bells.addView(ui.text("Sound Signals", 18, UiHelpers.INK))
        var row: LinearLayout? = null
        for (sound in Routine.SOUNDS.indices) {
            if (sound % 2 == 0) {
                row = LinearLayout(host)
                row.orientation = LinearLayout.HORIZONTAL
                val rowParams = LinearLayout.LayoutParams(-1, -2)
                rowParams.setMargins(0, ui.dp(2), 0, ui.dp(2))
                bells.addView(row, rowParams)
            }
            val btn = ui.button(Routine.SOUNDS[sound], Runnable { host.triggerSound(sound) })
            btn.textSize = 12f
            val iconRes = when (sound) {
                0 -> R.drawable.ic_bowl_small
                1 -> R.drawable.ic_bowl_large
                4 -> R.drawable.ic_woodblock
                else -> R.drawable.ic_meditation
            }
            ui.setButtonIcon(btn, iconRes)
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(if (sound % 2 == 0) 0 else ui.dp(4), 0, if (sound % 2 == 0) ui.dp(4) else 0, 0)
            row?.addView(btn, lp)
        }
    }
}
