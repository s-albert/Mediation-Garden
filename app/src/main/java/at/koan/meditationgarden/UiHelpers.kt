package at.koan.meditationgarden

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView

/**
 * Shared programmatic-UI factory functions used across all screens.
 *
 * Every helper mirrors the original private method in [MainActivity] but is
 * now reusable from any screen class that holds a reference to the host
 * [Activity].
 */
class UiHelpers(private val activity: Activity) {

    // ── Colour constants ───────────────────────────────────────────────
    companion object {
        val BG = 0xff121e1a.toInt()
        val CARD = 0xff1e2e27.toInt()
        val INK = 0xfff0f7f4.toInt()
        val MUTED = 0xffb0c4bc.toInt()
        val ACCENT = 0xff82ce9f.toInt()
    }

    // ── Dimension helper ───────────────────────────────────────────────
    fun dp(n: Int): Int {
        return Math.round(n * activity.resources.displayMetrics.density)
    }

    // ── Primitives ─────────────────────────────────────────────────────
    fun panel(color: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(18).toFloat()
        return d
    }

    fun text(value: String?, size: Int, color: Int): TextView {
        val t = TextView(activity)
        t.text = value
        t.setTextColor(color)
        t.textSize = size.toFloat()
        t.setPadding(0, dp(7), 0, dp(7))
        return t
    }

    fun title(content: LinearLayout, value: String?) {
        val t = text(value, 27, INK)
        t.setTypeface(null, Typeface.BOLD)
        content.addView(t)
    }

    fun note(content: LinearLayout, value: String?) {
        content.addView(text(value, 15, MUTED))
    }

    fun button(value: String?, action: Runnable): Button {
        val b = Button(activity)
        b.text = value
        b.setTextColor(INK)
        b.background = panel(CARD)
        b.isAllCaps = false
        b.setPadding(dp(16), dp(10), dp(16), dp(10))
        b.setOnClickListener { action.run() }
        return b
    }

    fun setButtonIcon(button: Button, iconRes: Int) {
        val icon = activity.getDrawable(iconRes)!!.mutate()
        icon.setTintList(button.textColors)
        icon.setBounds(0, 0, dp(24), dp(24))
        button.setCompoundDrawablesRelative(icon, null, null, null)
        button.compoundDrawablePadding = dp(8)
        button.setPaddingRelative(dp(16), button.paddingTop, dp(16), button.paddingBottom)
    }

    fun command(content: LinearLayout, value: String?, action: Runnable): Button {
        val b = button(value, action)
        val params = LinearLayout.LayoutParams(-1, -2)
        params.setMargins(0, dp(6), 0, dp(6))
        content.addView(b, params)
        return b
    }

    fun card(content: LinearLayout): LinearLayout {
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(10), dp(16), dp(10))
        box.background = panel(CARD)
        val params = LinearLayout.LayoutParams(-1, -2)
        params.setMargins(0, dp(8), 0, dp(8))
        content.addView(box, params)
        return box
    }

    // ── Form helpers ───────────────────────────────────────────────────
    fun form(): LinearLayout {
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(10), dp(20), dp(16))
        return box
    }

    fun scroll(box: LinearLayout?): ScrollView {
        val scroll = ScrollView(activity)
        scroll.addView(box)
        return scroll
    }

    fun field(box: LinearLayout, label: String?, value: String?, input: Int): EditText {
        box.addView(text(label, 14, MUTED))
        val e = EditText(activity)
        e.setTextColor(INK)
        e.setText(value)
        e.inputType = input
        e.isSingleLine = input != (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        box.addView(e)
        return e
    }

    fun number(box: LinearLayout, label: String?, value: Int): EditText {
        return field(box, label, value.toString(), InputType.TYPE_CLASS_NUMBER)
    }

    fun check(box: LinearLayout, label: String?, value: Boolean): CheckBox {
        val c = CheckBox(activity)
        c.text = label
        c.setTextColor(INK)
        c.isChecked = value
        box.addView(c)
        return c
    }

    fun select(box: LinearLayout, label: String?, values: Array<out String>, selected: Int): Spinner {
        label?.let { box.addView(text(it, 14, MUTED)) }
        val s = Spinner(activity)
        val adapter = ArrayAdapter<String?>(activity, android.R.layout.simple_spinner_dropdown_item, values)
        s.adapter = adapter
        s.setSelection(selected)
        box.addView(s)
        return s
    }

    fun slider(
        box: LinearLayout,
        label: String,
        minimum: Int,
        maximum: Int,
        value: Int,
        onChanged: ((Int) -> Unit)? = null
    ): SeekBar {
        val caption = text("$label: $value", 14, MUTED)
        box.addView(caption)
        val slider = SeekBar(activity)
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

    fun read(e: EditText, min: Int, max: Int, label: String?): Int {
        try {
            val n: Int = e.text.toString().trim { it <= ' ' }.toInt()
            if (n in min..max) return n
        } catch (ignored: NumberFormatException) {
        }
        throw IllegalArgumentException("$label must be between $min and $max.")
    }

    /**
     * Style a list of buttons as icon-only action buttons (no text, icon centred above).
     */
    fun iconOnlyButtons(buttons: List<Pair<Button, Int>>) {
        for ((actionButton, iconRes) in buttons) {
            val icon = activity.getDrawable(iconRes)!!.mutate()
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
    }

    /**
     * Style a list of buttons with top icon + text label (the "header action" style).
     */
    fun topIconButtons(buttons: List<Pair<Button, Int>>) {
        for ((actionButton, iconRes) in buttons) {
            val icon = activity.getDrawable(iconRes)!!.mutate()
            icon.setTintList(actionButton.textColors)
            icon.setBounds(0, 0, dp(24), dp(24))
            actionButton.setCompoundDrawablesRelative(null, icon, null, null)
            actionButton.compoundDrawablePadding = dp(4)
            actionButton.setPaddingRelative(dp(8), dp(8), dp(8), dp(8))
        }
    }
}
