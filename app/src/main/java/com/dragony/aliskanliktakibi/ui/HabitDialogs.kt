package com.dragony.aliskanliktakibi.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import com.dragony.aliskanliktakibi.R

/** Small glass pills used for presets, templates and choices on several screens. */
object HabitPills {

    /** A pill: glass when not selected, filled with [color] (white text) when selected. */
    fun make(ctx: Context, text: String, selected: Boolean, @ColorInt color: Int): TextView {
        val tv = TextView(ctx)
        tv.text = text
        tv.textSize = 15f
        tv.typeface = ctx.habitFont(R.font.inter_semibold)
        tv.includeFontPadding = false
        tv.gravity = Gravity.CENTER
        tv.maxLines = 1
        tv.minHeight = ctx.habitDp(40)
        tv.minWidth = ctx.habitDp(48)
        tv.setPadding(ctx.habitDp(16), ctx.habitDp(10), ctx.habitDp(16), ctx.habitDp(10))
        tv.isClickable = true
        tv.isFocusable = true
        style(ctx, tv, selected, color)
        tv.habitPressSpring(0.93f)
        return tv
    }

    fun style(ctx: Context, tv: TextView, selected: Boolean, @ColorInt color: Int) {
        if (selected) {
            tv.background = GradientDrawable().apply {
                cornerRadius = ctx.habitDpf(999f)
                setColor(color)
            }
            tv.setTextColor(Color.WHITE)
        } else {
            tv.background = HabitGlass.pill(ctx)
            tv.setTextColor(ctx.habitColor(R.attr.habit_textPrimary, Color.BLACK))
        }
        tv.isSelected = selected
    }

    fun margins(ctx: Context, end: Int = 8, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = ctx.habitDp(end)
            bottomMargin = ctx.habitDp(bottom)
        }
}

/** Liquid Glass dialogs: confirm, number entry (typed directly) and time entry. */
object HabitDialogs {

    private const val RED = 0xFFFF3B30.toInt()

    private fun cardBackground(ctx: Context): Drawable {
        val radius = 28f
        val solid = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.habitDpf(radius)
            setColor(ctx.habitColor(android.R.attr.colorBackground, Color.WHITE))
        }
        return LayerDrawable(arrayOf(solid, HabitGlass.card(ctx, radius)))
    }

    private fun redPill(ctx: Context): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = ctx.habitDpf(999f)
        setColor(RED)
    }

    /** Common setup: card look, buttons, window, pop-in. */
    private fun show(
        activity: Activity,
        root: View,
        destructive: Boolean,
        showKeyboard: Boolean,
        onOk: (Dialog) -> Unit,
    ): Dialog {
        val card = root.findViewById<View>(R.id.habit_dlg_card)
        card.background = cardBackground(activity)
        val cancel = root.findViewById<TextView>(R.id.habit_dlg_cancel)
        val ok = root.findViewById<TextView>(R.id.habit_dlg_ok)
        cancel.background = HabitGlass.pill(activity)
        ok.background = if (destructive) redPill(activity) else HabitGlass.accentPill(activity)
        cancel.habitPressSpring(0.95f)
        ok.habitPressSpring(0.95f)

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(true)
        cancel.setOnClickListener { dialog.dismiss() }
        ok.setOnClickListener { onOk(dialog) }
        // Touching outside the card closes it
        root.setOnClickListener { dialog.dismiss() }
        dialog.show()
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(if (activity.habitIsNight()) 0.55f else 0.32f)
            if (showKeyboard) {
                w.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                )
            }
        }
        card.alpha = 0f
        card.scaleX = 0.9f
        card.scaleY = 0.9f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(320L).setInterpolator(OvershootInterpolator(1.3f)).start()
        return dialog
    }

    fun confirm(
        activity: Activity,
        title: String,
        message: String,
        confirmText: String,
        destructive: Boolean = true,
        onConfirm: () -> Unit,
    ): Dialog {
        val root = activity.layoutInflater.inflate(R.layout.habit_dlg_confirm, FrameLayout(activity), false)
        root.findViewById<TextView>(R.id.habit_dlg_title).text = title
        root.findViewById<TextView>(R.id.habit_dlg_message).text = message
        val color = if (destructive) RED else activity.habitColor(R.attr.habit_accent, Color.BLUE)
        root.findViewById<View>(R.id.habit_dlg_icon_tile).background = HabitGlass.iconTile(activity, color, 26f)
        root.findViewById<ImageView>(R.id.habit_dlg_icon).apply {
            setImageResource(if (destructive) R.drawable.habit_ic_trash else R.drawable.habit_ic_check)
            setColorFilter(color)
        }
        root.findViewById<TextView>(R.id.habit_dlg_ok).text = confirmText
        return show(activity, root, destructive, false) { d ->
            d.dismiss()
            onConfirm()
        }
    }

    fun numberInput(
        activity: Activity,
        title: String,
        initial: Int,
        min: Int,
        max: Int,
        presets: List<Int>,
        suffix: String = "",
        onDone: (Int) -> Unit,
    ): Dialog {
        val root = activity.layoutInflater.inflate(R.layout.habit_dlg_number, FrameLayout(activity), false)
        root.findViewById<TextView>(R.id.habit_dlg_title).text = title
        val input = root.findViewById<EditText>(R.id.habit_dlg_number_input)
        input.filters = arrayOf(InputFilter.LengthFilter(max.toString().length))
        input.setText(initial.coerceIn(min, max).toString())
        root.findViewById<TextView>(R.id.habit_dlg_number_suffix).apply {
            text = suffix
            visibility = if (suffix.isBlank()) View.GONE else View.VISIBLE
        }
        root.findViewById<TextView>(R.id.habit_dlg_range).text =
            activity.getString(R.string.habit_dlg_range, min, max)

        val accent = activity.habitColor(R.attr.habit_accent, Color.BLUE)
        val row = root.findViewById<LinearLayout>(R.id.habit_dlg_presets)
        val pills = mutableListOf<Pair<Int, TextView>>()
        fun refreshPills() {
            val v = input.text.toString().toIntOrNull()
            pills.forEach { (value, pill) -> HabitPills.style(activity, pill, value == v, accent) }
        }
        presets.filter { it in min..max }.distinct().forEach { value ->
            val pill = HabitPills.make(activity, value.toString(), false, accent)
            pill.setOnClickListener {
                input.setText(value.toString())
                input.setSelection(input.text.length)
            }
            row.addView(pill, HabitPills.margins(activity))
            pills.add(value to pill)
        }
        root.findViewById<View>(R.id.habit_dlg_presets_scroll).visibility =
            if (pills.isEmpty()) View.GONE else View.VISIBLE
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshPills()
        })
        refreshPills()

        val finish: (Dialog) -> Unit = { d ->
            val v = (input.text.toString().toIntOrNull() ?: initial).coerceIn(min, max)
            d.dismiss()
            onDone(v)
        }
        val dialog = show(activity, root, false, true, finish)
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                finish(dialog); true
            } else false
        }
        input.requestFocus()
        input.selectAll()
        return dialog
    }

    fun timeInput(
        activity: Activity,
        title: String,
        initialMinutes: Int,
        presets: List<Int> = listOf(7 * 60, 9 * 60, 12 * 60, 18 * 60, 21 * 60),
        onDone: (Int) -> Unit,
    ): Dialog {
        val root = activity.layoutInflater.inflate(R.layout.habit_dlg_time, FrameLayout(activity), false)
        root.findViewById<TextView>(R.id.habit_dlg_title).text = title
        val hour = root.findViewById<EditText>(R.id.habit_dlg_hour)
        val minute = root.findViewById<EditText>(R.id.habit_dlg_minute)
        hour.filters = arrayOf(InputFilter.LengthFilter(2))
        minute.filters = arrayOf(InputFilter.LengthFilter(2))
        val start = initialMinutes.coerceIn(0, 1439)
        hour.setText(String.format(java.util.Locale.ROOT, "%02d", start / 60))
        minute.setText(String.format(java.util.Locale.ROOT, "%02d", start % 60))

        val accent = activity.habitColor(R.attr.habit_accent, Color.BLUE)
        val row = root.findViewById<LinearLayout>(R.id.habit_dlg_presets)
        val pills = mutableListOf<Pair<Int, TextView>>()
        fun current(): Int {
            val h = (hour.text.toString().toIntOrNull() ?: 0).coerceIn(0, 23)
            val m = (minute.text.toString().toIntOrNull() ?: 0).coerceIn(0, 59)
            return h * 60 + m
        }
        fun refreshPills() {
            val v = current()
            pills.forEach { (value, pill) -> HabitPills.style(activity, pill, value == v, accent) }
        }
        presets.forEach { value ->
            val pill = HabitPills.make(activity, HabitText.time(value), false, accent)
            pill.setOnClickListener {
                hour.setText(String.format(java.util.Locale.ROOT, "%02d", value / 60))
                minute.setText(String.format(java.util.Locale.ROOT, "%02d", value % 60))
            }
            row.addView(pill, HabitPills.margins(activity))
            pills.add(value to pill)
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshPills()
        }
        hour.addTextChangedListener(watcher)
        minute.addTextChangedListener(watcher)
        // Jump to the minutes once two hour digits are typed
        hour.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (hour.hasFocus() && count > 0 && (s?.length ?: 0) >= 2) {
                    minute.requestFocus()
                    minute.selectAll()
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        hour.setOnFocusChangeListener { _, has -> if (has) hour.post { hour.selectAll() } }
        minute.setOnFocusChangeListener { _, has -> if (has) minute.post { minute.selectAll() } }
        refreshPills()

        val finish: (Dialog) -> Unit = { d ->
            val v = current()
            d.dismiss()
            onDone(v)
        }
        val dialog = show(activity, root, false, true, finish)
        minute.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                finish(dialog); true
            } else false
        }
        hour.requestFocus()
        hour.selectAll()
        return dialog
    }
}
