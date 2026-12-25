package com.dragony.aliskanliktakibi.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.CycleInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.Habit
import com.dragony.aliskanliktakibi.data.HabitEmoji
import com.dragony.aliskanliktakibi.data.HabitFreq
import com.dragony.aliskanliktakibi.data.HabitPalette
import com.dragony.aliskanliktakibi.data.HabitStore
import com.dragony.aliskanliktakibi.data.HabitTemplate
import com.dragony.aliskanliktakibi.data.HabitTemplates
import com.dragony.aliskanliktakibi.notify.HabitNotifier
import java.time.DayOfWeek
import java.time.LocalDate

/** Add or edit one habit: name, icon, color, frequency, daily goal, reminders and a note. */
class EditHabitActivity : HabitBaseActivity() {

    companion object {
        const val EXTRA_ID = "habit_id"
        const val EXTRA_TEMPLATE = "template"

        fun intent(ctx: Context, id: String? = null, template: Int = -1): Intent =
            Intent(ctx, EditHabitActivity::class.java).apply {
                if (id != null) putExtra(EXTRA_ID, id)
                if (template >= 0) putExtra(EXTRA_TEMPLATE, template)
            }

        private const val K_EMOJI = "emoji"
        private const val K_COLOR = "color"
        private const val K_FREQ = "freq"
        private const val K_DAYS = "days"
        private const val K_PER_WEEK = "per_week"
        private const val K_TARGET = "target"
        private const val K_REMINDERS = "reminders"
        private const val K_REM_ON = "rem_on"
        private val GOALS = listOf(1, 2, 3, 5, 8, 10)
    }

    private var existing: Habit? = null

    // Draft
    private var emoji = "✨"
    private var color = 0
    private var freq = HabitFreq.DAILY
    private var days = Habit.ALL_DAYS
    private var perWeek = 3
    private var target = 1
    private var reminders = mutableListOf<Int>()
    private var remindersOn = false

    private lateinit var name: EditText
    private lateinit var unit: EditText
    private lateinit var note: EditText
    private lateinit var tile: FrameLayout
    private lateinit var emojiView: TextView
    private lateinit var save: TextView
    private lateinit var freqSeg: HabitSegmentedControl
    private lateinit var daysRow: LinearLayout
    private lateinit var perWeekFlow: HabitFlowLayout
    private lateinit var freqHint: TextView
    private lateinit var goalFlow: HabitFlowLayout
    private lateinit var goalHint: TextView
    private lateinit var reminderSwitch: HabitSwitch
    private lateinit var timesFlow: HabitFlowLayout
    private lateinit var notifHint: TextView
    private val emojiCells = mutableListOf<Pair<String, TextView>>()
    private val colorCells = mutableListOf<Pair<Int, FrameLayout>>()

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        updateNotifHint()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.habit_edit_activity)

        existing = HabitStore.habit(this, intent.getStringExtra(EXTRA_ID))
        val content = findViewById<LinearLayout>(R.id.habit_edit_content)
        val side = habitDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.habit_edit_root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            content.setPadding(
                bars.left + side, bars.top, bars.right + side,
                maxOf(bars.bottom, ime.bottom) + habitDp(28),
            )
            insets
        }

        name = findViewById(R.id.habit_edit_name)
        unit = findViewById(R.id.habit_edit_unit)
        note = findViewById(R.id.habit_edit_note)
        tile = findViewById(R.id.habit_edit_tile)
        emojiView = findViewById(R.id.habit_edit_emoji)
        save = findViewById(R.id.habit_edit_save)
        freqSeg = findViewById(R.id.habit_edit_freq)
        daysRow = findViewById(R.id.habit_edit_days)
        perWeekFlow = findViewById(R.id.habit_edit_perweek)
        freqHint = findViewById(R.id.habit_edit_freq_hint)
        goalFlow = findViewById(R.id.habit_edit_goal_pills)
        goalHint = findViewById(R.id.habit_edit_goal_hint)
        reminderSwitch = findViewById(R.id.habit_edit_reminder_switch)
        timesFlow = findViewById(R.id.habit_edit_times)
        notifHint = findViewById(R.id.habit_edit_notif_hint)

        listOf(
            R.id.habit_edit_card_name, R.id.habit_edit_card_icon, R.id.habit_edit_card_freq,
            R.id.habit_edit_card_goal, R.id.habit_edit_card_reminder, R.id.habit_edit_card_note,
            R.id.habit_edit_card_manage,
        ).forEach { findViewById<View>(it).background = HabitGlass.card(this, 24f) }
        unit.background = HabitGlass.pill(this)

        val close = findViewById<ImageView>(R.id.habit_edit_close)
        close.background = HabitGlass.circle(this)
        close.habitPressSpring(0.9f)
        close.setOnClickListener { finish() }
        save.background = HabitGlass.accentPill(this)
        save.habitPressSpring(0.94f)
        save.setOnClickListener { save() }

        // Starting values
        val e = existing
        if (e != null) {
            findViewById<TextView>(R.id.habit_edit_title).setText(R.string.habit_edit_edit)
            emoji = e.emoji; color = e.color; freq = e.freq; days = e.days; perWeek = e.perWeek
            target = e.target; reminders = e.reminders.toMutableList(); remindersOn = e.remindersOn
            if (savedInstanceState == null) {
                name.setText(e.name)
                unit.setText(e.unit)
                note.setText(e.note)
            }
        } else {
            color = HabitStore.habits(this, true).size % HabitPalette.colors.size
            val t = intent.getIntExtra(EXTRA_TEMPLATE, -1)
            if (savedInstanceState == null && t in HabitTemplates.all.indices) applyTemplate(HabitTemplates.all[t])
        }
        savedInstanceState?.let { s ->
            emoji = s.getString(K_EMOJI, emoji)
            color = s.getInt(K_COLOR, color)
            freq = HabitFreq.of(s.getString(K_FREQ))
            days = s.getInt(K_DAYS, days)
            perWeek = s.getInt(K_PER_WEEK, perWeek)
            target = s.getInt(K_TARGET, target)
            reminders = (s.getIntArray(K_REMINDERS) ?: IntArray(0)).toMutableList()
            remindersOn = s.getBoolean(K_REM_ON, remindersOn)
        }

        buildTemplates()
        buildIconCard()
        buildFrequency()
        buildGoal()
        buildReminders()
        buildManage()

        // "Done" on the keyboard closes it
        listOf(name, unit).forEach { field ->
            field.setOnEditorActionListener { v, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_NULL) {
                    hideKeyboard(v)
                    true
                } else false
            }
        }
        name.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updateSave()
        })
        refreshAll()
        if (e == null && savedInstanceState == null && name.text.isNullOrEmpty()) {
            name.requestFocus()
        }
    }

    override fun onResume() {
        super.onResume()
        updateNotifHint()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(K_EMOJI, emoji)
        outState.putInt(K_COLOR, color)
        outState.putString(K_FREQ, freq.id)
        outState.putInt(K_DAYS, days)
        outState.putInt(K_PER_WEEK, perWeek)
        outState.putInt(K_TARGET, target)
        outState.putIntArray(K_REMINDERS, reminders.toIntArray())
        outState.putBoolean(K_REM_ON, remindersOn)
    }

    private fun habitColorInt(): Int = HabitPalette.color(color)

    private fun hideKeyboard(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    /* ---------------- Templates ---------------- */

    private fun applyTemplate(t: HabitTemplate) {
        name.setText(getString(t.nameRes))
        name.setSelection(name.text.length)
        emoji = t.emoji
        color = t.color
        freq = t.freq
        perWeek = t.perWeek
        days = Habit.ALL_DAYS
        target = t.target
        unit.setText(if (t.unitRes != 0) getString(t.unitRes) else "")
        if (t.reminder >= 0) {
            reminders = mutableListOf(t.reminder)
            remindersOn = true
        } else {
            reminders = mutableListOf()
            remindersOn = false
        }
    }

    private fun buildTemplates() {
        val scroll = findViewById<View>(R.id.habit_edit_templates_scroll)
        if (existing != null) {
            scroll.visibility = View.GONE
            return
        }
        val row = findViewById<LinearLayout>(R.id.habit_edit_templates)
        HabitTemplates.all.forEach { t ->
            val pill = HabitPills.make(this, t.emoji + "  " + getString(t.nameRes), false, Color.TRANSPARENT)
            pill.setOnClickListener {
                applyTemplate(t)
                refreshAll()
            }
            row.addView(pill, HabitPills.margins(this))
        }
    }

    /* ---------------- Icon and color ---------------- */

    private fun buildIconCard() {
        val card = findViewById<LinearLayout>(R.id.habit_edit_card_icon)
        val perRow = 8
        HabitEmoji.all.chunked(perRow).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { em ->
                val cell = TextView(this).apply {
                    text = em
                    textSize = 22f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    isClickable = true
                    isFocusable = true
                    contentDescription = getString(R.string.habit_edit_emoji_desc, em)
                    habitPressSpring(0.85f)
                    setOnClickListener {
                        emoji = em
                        refreshIcon()
                    }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, habitDp(42), 1f).apply {
                    setMargins(habitDp(2), habitDp(2), habitDp(2), habitDp(2))
                })
                emojiCells.add(em to cell)
            }
            // keep the cell width the same in a short last row
            repeat(perRow - chunk.size) {
                row.addView(View(this), LinearLayout.LayoutParams(0, habitDp(42), 1f))
            }
            card.addView(row)
        }
        val divider = View(this).apply {
            setBackgroundColor(habitAlpha(habitColor(R.attr.habit_textPrimary, Color.BLACK), 0.10f))
        }
        card.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, habitDp(1)).apply {
            topMargin = habitDp(10); bottomMargin = habitDp(12)
        })
        val colors = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        HabitPalette.colors.forEachIndexed { i, c ->
            val sw = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = getString(R.string.habit_edit_color_desc, i + 1)
                habitPressSpring(0.85f)
                setOnClickListener {
                    color = i
                    refreshIcon()
                }
            }
            val tick = ImageView(this).apply {
                setImageResource(R.drawable.habit_ic_tick)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            sw.addView(tick, FrameLayout.LayoutParams(habitDp(16), habitDp(16), Gravity.CENTER))
            sw.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
            colors.addView(sw, LinearLayout.LayoutParams(0, habitDp(30), 1f).apply {
                marginStart = habitDp(3); marginEnd = habitDp(3)
            })
            colorCells.add(i to sw)
        }
        card.addView(colors)
    }

    private fun refreshIcon() {
        val c = habitColorInt()
        tile.background = HabitGlass.iconTile(this, c, 18f)
        emojiView.text = emoji
        emojiCells.forEach { (em, cell) ->
            cell.background = if (em == emoji) GradientDrawable().apply {
                cornerRadius = habitDpf(12f)
                setColor(habitAlpha(c, 0.22f))
                setStroke(habitDp(2), c)
            } else null
            cell.isSelected = em == emoji
        }
        colorCells.forEach { (i, sw) ->
            val sel = i == color
            val col = HabitPalette.color(i)
            val dot = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col) }
            sw.background = if (sel) {
                val ring = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(habitDp(2), col)
                }
                LayerDrawable(arrayOf(ring, dot)).apply {
                    val inset = habitDp(4)
                    setLayerInset(1, inset, inset, inset, inset)
                }
            } else dot
            sw.getChildAt(0).visibility = if (sel) View.VISIBLE else View.INVISIBLE
            sw.isSelected = sel
        }
        // pills on other cards use the habit color
        refreshFrequency()
        refreshGoal()
        refreshReminders()
    }

    /* ---------------- Frequency ---------------- */

    private fun buildFrequency() {
        freqSeg.setSegments(
            listOf(
                getString(R.string.habit_edit_freq_daily),
                getString(R.string.habit_edit_freq_days),
                getString(R.string.habit_edit_freq_weekly),
            )
        )
        freqSeg.setOnSegmentSelectedListener { i ->
            freq = when (i) {
                1 -> HabitFreq.DAYS
                2 -> HabitFreq.WEEKLY
                else -> HabitFreq.DAILY
            }
            if (freq == HabitFreq.DAYS && days == Habit.ALL_DAYS) days = Habit.WEEKDAYS
            refreshFrequency()
        }
        val names = HabitText.weekdayShort(this)
        DayOfWeek.values().forEach { dow ->
            val b = TextView(this).apply {
                text = names[dow.value - 1]
                textSize = 14f
                typeface = habitFont(R.font.inter_semibold)
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = true
                isFocusable = true
                habitPressSpring(0.88f)
                setOnClickListener {
                    val bit = Habit.dayBit(dow)
                    val next = days xor bit
                    if (next and Habit.ALL_DAYS != 0) {
                        days = next
                        refreshFrequency()
                    }
                }
            }
            daysRow.addView(b, LinearLayout.LayoutParams(0, habitDp(40), 1f).apply {
                marginStart = habitDp(2); marginEnd = habitDp(2)
            })
        }
        for (n in 1..6) {
            val pill = HabitPills.make(this, getString(R.string.habit_edit_perweek, n), false, habitColorInt())
            pill.tag = n
            pill.setOnClickListener {
                perWeek = n
                refreshFrequency()
            }
            perWeekFlow.addView(pill)
        }
    }

    private fun refreshFrequency() {
        val c = habitColorInt()
        freqSeg.setSelectedIndex(
            when (freq) {
                HabitFreq.DAILY -> 0
                HabitFreq.DAYS -> 1
                HabitFreq.WEEKLY -> 2
            }, false
        )
        daysRow.visibility = if (freq == HabitFreq.DAYS) View.VISIBLE else View.GONE
        perWeekFlow.visibility = if (freq == HabitFreq.WEEKLY) View.VISIBLE else View.GONE
        DayOfWeek.values().forEachIndexed { i, dow ->
            val b = daysRow.getChildAt(i) as TextView
            val on = (days and Habit.dayBit(dow)) != 0
            b.background = if (on) GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
            } else HabitGlass.circle(this)
            b.setTextColor(if (on) Color.WHITE else habitColor(R.attr.habit_textPrimary, Color.BLACK))
            b.isSelected = on
        }
        for (i in 0 until perWeekFlow.childCount) {
            val p = perWeekFlow.getChildAt(i) as TextView
            HabitPills.style(this, p, p.tag == perWeek, c)
        }
        freqHint.text = when (freq) {
            HabitFreq.DAILY -> getString(R.string.habit_edit_freq_hint_daily)
            HabitFreq.DAYS -> getString(R.string.habit_edit_freq_hint_days)
            HabitFreq.WEEKLY -> getString(R.string.habit_edit_freq_hint_weekly, perWeek)
        }
    }

    /* ---------------- Goal ---------------- */

    private fun buildGoal() {
        GOALS.forEach { g ->
            val pill = HabitPills.make(this, g.toString(), false, habitColorInt())
            pill.tag = g
            pill.setOnClickListener {
                target = g
                refreshGoal()
            }
            goalFlow.addView(pill)
        }
        val custom = HabitPills.make(this, getString(R.string.habit_edit_goal_custom), false, habitColorInt())
        custom.tag = "custom"
        custom.setOnClickListener {
            HabitDialogs.numberInput(
                this, getString(R.string.habit_edit_goal_title), target, 1, Habit.MAX_TARGET,
                listOf(4, 6, 12, 15, 20, 30), unit.text.toString().trim(),
            ) { v ->
                target = v
                refreshGoal()
            }
        }
        goalFlow.addView(custom)
    }

    private fun refreshGoal() {
        val c = habitColorInt()
        for (i in 0 until goalFlow.childCount) {
            val p = goalFlow.getChildAt(i) as TextView
            if (p.tag == "custom") {
                val isCustom = target !in GOALS
                p.text = if (isCustom) target.toString() + " ✎" else getString(R.string.habit_edit_goal_custom)
                HabitPills.style(this, p, isCustom, c)
            } else {
                HabitPills.style(this, p, p.tag == target, c)
            }
        }
        goalHint.text = if (target <= 1) getString(R.string.habit_edit_goal_hint_one)
        else getString(R.string.habit_edit_goal_hint_many, target)
        unit.visibility = if (target > 1) View.VISIBLE else View.GONE
    }

    /* ---------------- Reminders ---------------- */

    private fun buildReminders() {
        val row = findViewById<View>(R.id.habit_edit_reminder_row)
        row.setOnClickListener { reminderSwitch.performClick() }
        reminderSwitch.contentDescription = getString(R.string.habit_edit_reminders)
        reminderSwitch.onCheckedChange = { on ->
            remindersOn = on
            if (on && reminders.isEmpty()) reminders.add(9 * 60)
            if (on && HabitNotifier.needsPermission(this)) {
                askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            refreshReminders()
        }
        notifHint.setOnClickListener {
            val tries = listOf(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            for (i in tries) {
                try {
                    startActivity(i); return@setOnClickListener
                } catch (e: ActivityNotFoundException) {
                    // next
                }
            }
        }
    }

    private fun refreshReminders() {
        reminderSwitch.setChecked(remindersOn, false)
        timesFlow.removeAllViews()
        timesFlow.visibility = if (remindersOn) View.VISIBLE else View.GONE
        val c = habitColorInt()
        reminders.sort()
        reminders.forEach { m ->
            val pill = HabitPills.make(this, "⏰  " + HabitText.time(m), true, c)
            pill.contentDescription = getString(R.string.habit_edit_time_desc, HabitText.time(m))
            pill.setOnClickListener {
                HabitDialogs.timeInput(this, getString(R.string.habit_edit_time_title), m) { v ->
                    reminders.remove(m)
                    if (v !in reminders) reminders.add(v)
                    refreshReminders()
                }
            }
            pill.setOnLongClickListener {
                reminders.remove(m)
                if (reminders.isEmpty()) remindersOn = false
                refreshReminders()
                true
            }
            timesFlow.addView(pill)
        }
        if (reminders.size < Habit.MAX_REMINDERS) {
            val add = HabitPills.make(this, getString(R.string.habit_edit_add_time), false, c)
            add.setOnClickListener {
                val next = ((reminders.maxOrNull() ?: (8 * 60)) + 3 * 60).let { if (it > 23 * 60) 12 * 60 else it }
                HabitDialogs.timeInput(this, getString(R.string.habit_edit_time_title), next) { v ->
                    if (v !in reminders) reminders.add(v)
                    refreshReminders()
                }
            }
            timesFlow.addView(add)
        }
        updateNotifHint()
    }

    private fun updateNotifHint() {
        if (!::notifHint.isInitialized) return
        notifHint.visibility = if (remindersOn && !HabitNotifier.canPost(this)) View.VISIBLE else View.GONE
    }

    /* ---------------- Archive / delete ---------------- */

    private fun buildManage() {
        val e = existing ?: return
        val card = findViewById<LinearLayout>(R.id.habit_edit_card_manage)
        card.visibility = View.VISIBLE
        card.addView(manageRow(
            if (e.archived) R.drawable.habit_edit_ic_restore else R.drawable.habit_edit_ic_archive,
            if (e.archived) R.string.habit_edit_restore else R.string.habit_edit_archive,
            habitColor(R.attr.habit_textPrimary, Color.BLACK),
        ) {
            HabitStore.setArchived(this, e.id, !e.archived)
            finish()
        })
        card.addView(View(this).apply {
            setBackgroundColor(habitAlpha(habitColor(R.attr.habit_textPrimary, Color.BLACK), 0.10f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, habitDp(1)).apply { marginStart = habitDp(52) })
        card.addView(manageRow(R.drawable.habit_ic_trash, R.string.habit_edit_delete, RED) {
            HabitDialogs.confirm(
                this, getString(R.string.habit_edit_delete_title),
                getString(R.string.habit_edit_delete_msg, e.name), getString(R.string.habit_delete),
            ) {
                HabitStore.delete(this, e.id)
                finish()
            }
        })
    }

    private fun manageRow(icon: Int, title: Int, color: Int, onTap: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = habitDp(56)
            setPadding(habitDp(16), habitDp(10), habitDp(16), habitDp(10))
            isClickable = true
            isFocusable = true
            habitPressSpring(0.98f)
            setOnClickListener { onTap() }
        }
        row.addView(ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(color)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(habitDp(22), habitDp(22)))
        row.addView(TextView(this).apply {
            setText(title)
            textSize = 16f
            typeface = habitFont(R.font.inter_medium)
            includeFontPadding = false
            setTextColor(color)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = habitDp(14) })
        return row
    }

    /* ---------------- Save ---------------- */

    private fun refreshAll() {
        refreshIcon()
        updateSave()
    }

    private fun updateSave() {
        save.alpha = if (name.text.toString().isBlank()) 0.45f else 1f
    }

    private fun save() {
        val n = name.text.toString().trim()
        if (n.isEmpty()) {
            Toast.makeText(this, R.string.habit_edit_name_needed, Toast.LENGTH_SHORT).show()
            name.requestFocus()
            name.animate().translationX(habitDpf(8f)).setInterpolator(CycleInterpolator(3f))
                .setDuration(380L).withEndAction { name.translationX = 0f }.start()
            return
        }
        val e = existing
        val habit = Habit(
            id = e?.id ?: HabitStore.newId(),
            name = n,
            emoji = emoji,
            color = color,
            freq = freq,
            days = if (freq == HabitFreq.DAYS) days else Habit.ALL_DAYS,
            perWeek = perWeek,
            target = target,
            unit = if (target > 1) unit.text.toString().trim() else "",
            reminders = reminders.toList(),
            remindersOn = remindersOn && reminders.isNotEmpty(),
            note = note.text.toString().trim(),
            createdDay = e?.createdDay ?: LocalDate.now().toEpochDay(),
            archived = e?.archived ?: false,
            order = e?.order ?: 0,
        )
        HabitStore.save(this, habit)
        finish()
    }

    private val RED = 0xFFFF3B30.toInt()
}
