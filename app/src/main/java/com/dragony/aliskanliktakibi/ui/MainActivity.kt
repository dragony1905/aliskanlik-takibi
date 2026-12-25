package com.dragony.aliskanliktakibi.ui

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.Habit
import com.dragony.aliskanliktakibi.data.HabitFreq
import com.dragony.aliskanliktakibi.data.HabitPrefs
import com.dragony.aliskanliktakibi.data.HabitStats
import com.dragony.aliskanliktakibi.data.HabitStore
import com.dragony.aliskanliktakibi.data.HabitTemplates
import com.dragony.aliskanliktakibi.notify.HabitNotifier
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Main screen. "Today" tab: a strip of the last 7 days, a summary ring for the chosen day and
 * one glass row per habit with a one-tap check. "Statistics" tab: overview numbers, the
 * all-habits heat map, the last 7 days and every habit's 30-day rate.
 */
class MainActivity : HabitBaseActivity(), HabitStore.Listener {

    private lateinit var content: LinearLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var tabs: HabitSegmentedControl
    private lateinit var todayBox: LinearLayout
    private lateinit var statsBox: LinearLayout
    private lateinit var weekRow: LinearLayout
    private lateinit var summaryCard: LinearLayout
    private lateinit var summaryRing: HabitMiniRing
    private lateinit var summaryTitle: TextView
    private lateinit var summarySub: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var emptyBox: LinearLayout

    private var selected: LocalDate = LocalDate.now()
    private var tab = 0
    private var structure: List<String> = emptyList()
    private val rows = mutableMapOf<String, Row>()
    private val dayCells = mutableListOf<Pair<LocalDate, DayCell>>()
    private var lastToday: LocalDate = LocalDate.now()

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private class Row(
        val card: LinearLayout,
        val tile: FrameLayout,
        val emoji: TextView,
        val name: TextView,
        val sub: TextView,
        val streakBox: LinearLayout,
        val streakText: TextView,
        val check: HabitCheckButton,
    )

    private class DayCell(val root: LinearLayout, val label: TextView, val ring: HabitMiniRing)

    private val locale: Locale get() = resources.configuration.locales[0]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.habit_activity_main)
        tab = savedInstanceState?.getInt(K_TAB, 0) ?: 0
        savedInstanceState?.getLong(K_DAY, Long.MIN_VALUE)?.takeIf { it != Long.MIN_VALUE }?.let {
            selected = LocalDate.ofEpochDay(it)
        }

        content = findViewById(R.id.habit_main_content)
        scroll = findViewById(R.id.habit_main_scroll)
        val fab = findViewById<ImageView>(R.id.habit_main_fab)
        fab.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(habitColor(R.attr.habit_accent, Color.BLUE), habitColor(R.attr.habit_accent2, Color.BLUE)),
        ).apply { shape = GradientDrawable.OVAL }
        fab.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        fab.habitPressSpring(0.9f)
        fab.setOnClickListener { startActivity(EditHabitActivity.intent(this)) }

        val side = habitDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.habit_main_root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            content.setPadding(bars.left + side, bars.top + habitDp(6), bars.right + side, bars.bottom + habitDp(110))
            (fab.layoutParams as FrameLayout.LayoutParams).apply {
                bottomMargin = bars.bottom + habitDp(24)
                marginEnd = bars.right + habitDp(22)
                fab.layoutParams = this
            }
            insets
        }

        buildHeader()
        todayBox = vertical()
        statsBox = vertical()
        content.addView(todayBox)
        content.addView(statsBox)
        buildToday()
        showTab(tab, false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(K_TAB, tab)
        outState.putLong(K_DAY, selected.toEpochDay())
    }

    override fun onStart() {
        super.onStart()
        HabitStore.addListener(this)
        val today = LocalDate.now()
        if (today != lastToday) {
            // the date changed while the app was in the background
            if (selected == lastToday) selected = today
            lastToday = today
            buildWeekStrip()
        }
        refresh(false)
    }

    override fun onStop() {
        HabitStore.removeListener(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        maybeAskNotifications()
    }

    override fun onHabitsChanged() {
        runOnUiThread { refresh(true) }
    }

    /* ---------------- Building blocks ---------------- */

    private fun vertical(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun text(size: Float, font: Int, colorAttr: Int = R.attr.habit_textPrimary): TextView = TextView(this).apply {
        textSize = size
        typeface = habitFont(font)
        includeFontPadding = false
        setTextColor(habitColor(colorAttr, Color.BLACK))
    }

    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = habitDp(top) }

    private fun card(radius: Float = 24f): LinearLayout = vertical().apply {
        background = HabitGlass.card(this@MainActivity, radius)
        setPadding(habitDp(16), habitDp(16), habitDp(16), habitDp(16))
    }

    private fun sectionTitle(res: Int, top: Int = 24): TextView =
        text(13f, R.font.inter_semibold, R.attr.habit_textMuted).apply {
            setText(res)
            isAllCaps = true
            letterSpacing = 0.06f
            layoutParams = lp(top = top).apply { marginStart = habitDp(6); bottomMargin = habitDp(8) }
        }

    private fun haptic(v: View) {
        v.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
    }

    /* ---------------- Header and tabs ---------------- */

    private fun buildHeader() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = lp(top = 10)
        }
        val col = vertical().apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        val date = text(13f, R.font.inter_semibold, R.attr.habit_textMuted).apply {
            text = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)).uppercase(locale)
            letterSpacing = 0.05f
        }
        val title = text(30f, R.font.inter_bold).apply {
            setText(R.string.habit_title)
            letterSpacing = -0.02f
            layoutParams = lp(top = 6)
        }
        col.addView(date)
        col.addView(title)
        val settings = ImageView(this).apply {
            setImageResource(R.drawable.habit_ic_settings)
            imageTintList = ColorStateList.valueOf(habitColor(R.attr.habit_textPrimary, Color.BLACK))
            setPadding(habitDp(11), habitDp(11), habitDp(11), habitDp(11))
            background = HabitGlass.circle(this@MainActivity)
            contentDescription = getString(R.string.habit_settings)
            isClickable = true
            isFocusable = true
            habitPressSpring(0.9f)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        row.addView(col)
        row.addView(settings, LinearLayout.LayoutParams(habitDp(44), habitDp(44)))
        content.addView(row)

        tabs = HabitSegmentedControl(this)
        tabs.setSegments(listOf(getString(R.string.habit_tab_today), getString(R.string.habit_tab_stats)))
        tabs.setSelectedIndex(tab, false)
        tabs.setOnSegmentSelectedListener { i -> showTab(i, true) }
        content.addView(tabs, lp(top = 18))
    }

    private fun showTab(i: Int, animate: Boolean) {
        tab = i
        todayBox.visibility = if (i == 0) View.VISIBLE else View.GONE
        statsBox.visibility = if (i == 1) View.VISIBLE else View.GONE
        if (i == 1) buildStats(animate)
        if (animate) {
            val box = if (i == 0) todayBox else statsBox
            box.alpha = 0f
            box.translationY = habitDpf(10f)
            box.animate().alpha(1f).translationY(0f).setDuration(260L).start()
        }
    }

    /* ---------------- Today tab ---------------- */

    private fun buildToday() {
        weekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(top = 18)
        }
        todayBox.addView(weekRow)
        buildWeekStrip()

        summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = HabitGlass.card(this@MainActivity, 24f)
            setPadding(habitDp(16), habitDp(14), habitDp(16), habitDp(14))
            layoutParams = lp(top = 14)
        }
        summaryRing = HabitMiniRing(this).apply {
            strokeFactor = 0.11f
            textSizeFactor = 0.26f
        }
        summaryCard.addView(summaryRing, LinearLayout.LayoutParams(habitDp(62), habitDp(62)))
        val col = vertical().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = habitDp(16)
            }
        }
        summaryTitle = text(18f, R.font.inter_semibold)
        summarySub = text(14f, R.font.inter_regular, R.attr.habit_textMuted).apply {
            layoutParams = lp(top = 6)
            setLineSpacing(habitDpf(2f), 1f)
        }
        col.addView(summaryTitle)
        col.addView(summarySub)
        summaryCard.addView(col)
        todayBox.addView(summaryCard)

        listBox = vertical()
        todayBox.addView(listBox)
        emptyBox = vertical()
        todayBox.addView(emptyBox)
    }

    private fun buildWeekStrip() {
        weekRow.removeAllViews()
        dayCells.clear()
        val today = LocalDate.now()
        val names = HabitText.weekdayShort(this)
        for (i in 6 downTo 0) {
            val day = today.minusDays(i.toLong())
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, habitDp(8), 0, habitDp(8))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = habitDp(2); marginEnd = habitDp(2)
                }
            }
            val label = text(12f, R.font.inter_semibold, R.attr.habit_textMuted).apply {
                text = names[day.dayOfWeek.value - 1]
                gravity = Gravity.CENTER
            }
            val ring = HabitMiniRing(this).apply {
                centerText = day.dayOfMonth.toString()
                textSizeFactor = 0.36f
                strokeFactor = 0.09f
                bold = false
            }
            cell.addView(label)
            cell.addView(ring, LinearLayout.LayoutParams(habitDp(38), habitDp(38)).apply { topMargin = habitDp(6) })
            cell.habitPressSpring(0.92f)
            cell.setOnClickListener {
                if (selected != day) {
                    selected = day
                    refresh(true)
                }
            }
            weekRow.addView(cell)
            dayCells.add(day to DayCell(cell, label, ring))
        }
    }

    private fun dayLabel(day: LocalDate): String {
        val today = LocalDate.now()
        return when (day) {
            today -> getString(R.string.habit_today_label)
            today.minusDays(1) -> getString(R.string.habit_yesterday_label)
            else -> day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", locale))
        }
    }

    /** Habits shown for [day]: planned ones first, then the ones not planned that day. */
    private fun sections(habits: List<Habit>, day: LocalDate): Pair<List<Habit>, List<Habit>> {
        val planned = mutableListOf<Habit>()
        val rest = mutableListOf<Habit>()
        habits.forEach { h ->
            val counts = HabitStore.counts(this, h.id)
            if (day.isBefore(LocalDate.ofEpochDay(h.createdDay)) && (counts[day.toEpochDay()] ?: 0) == 0) return@forEach
            val isPlanned = when (h.freq) {
                HabitFreq.WEEKLY -> HabitStats.isDone(h, counts, day) ||
                    HabitStats.doneInWeek(h, counts, day) < h.perWeek
                else -> h.isScheduled(day)
            }
            if (isPlanned) planned.add(h) else rest.add(h)
        }
        return planned to rest
    }

    private fun refresh(animate: Boolean) {
        val habits = HabitStore.habits(this)
        refreshWeek(habits, animate)
        if (habits.isEmpty()) {
            summaryCard.visibility = View.GONE
            weekRow.visibility = View.GONE
            listBox.removeAllViews()
            rows.clear()
            structure = emptyList()
            if (emptyBox.childCount == 0) buildEmpty()
            emptyBox.visibility = View.VISIBLE
        } else {
            summaryCard.visibility = View.VISIBLE
            weekRow.visibility = View.VISIBLE
            emptyBox.visibility = View.GONE
            emptyBox.removeAllViews()
            refreshList(habits, animate)
        }
        if (tab == 1) buildStats(false)
    }

    private fun refreshWeek(habits: List<Habit>, animate: Boolean) {
        val all = habits.associate { it.id to HabitStore.counts(this, it.id) }
        val accent = habitColor(R.attr.habit_accent, Color.BLUE)
        dayCells.forEach { (day, cell) ->
            val v = HabitStats.overallDay(habits, all, day)
            cell.ring.setProgress(if (v < 0f) 0f else v, animate)
            val isSel = day == selected
            cell.root.background = if (isSel) HabitGlass.card(this, 18f) else null
            val isToday = day == LocalDate.now()
            cell.label.setTextColor(
                if (isToday) accent else habitColor(R.attr.habit_textMuted, Color.GRAY)
            )
            cell.label.typeface = habitFont(if (isToday) R.font.inter_bold else R.font.inter_semibold)
            cell.ring.bold = isSel || isToday
            cell.ring.textColor = habitColor(R.attr.habit_textPrimary, Color.BLACK)
            cell.root.contentDescription = if (isSel) getString(R.string.habit_selected, dayLabel(day)) else dayLabel(day)
            cell.root.isSelected = isSel
        }
    }

    private fun refreshList(habits: List<Habit>, animate: Boolean) {
        val (planned, rest) = sections(habits, selected)
        val newStructure = planned.map { it.id } + listOf("|") + rest.map { it.id }
        if (newStructure != structure) {
            structure = newStructure
            listBox.removeAllViews()
            rows.clear()
            if (planned.isNotEmpty()) {
                listBox.addView(sectionTitle(R.string.habit_section_planned, 22))
                planned.forEach { h -> listBox.addView(makeRow(h)) }
            }
            if (rest.isNotEmpty()) {
                listBox.addView(sectionTitle(R.string.habit_section_rest, 22))
                rest.forEach { h -> listBox.addView(makeRow(h).also { it.alpha = 0.72f }) }
            }
            if (planned.isEmpty()) {
                listBox.addView(
                    text(15f, R.font.inter_medium, R.attr.habit_textMuted).apply {
                        setText(R.string.habit_nothing_today)
                        gravity = Gravity.CENTER
                        layoutParams = lp(top = 26)
                    }, 0
                )
            }
            habits.forEach { h -> rows[h.id]?.let { bindRow(it, h, false) } }
        } else {
            habits.forEach { h -> rows[h.id]?.let { bindRow(it, h, animate) } }
        }

        // Summary for the chosen day
        val done = planned.count { HabitStore.isDone(this, it, selected) }
        val total = planned.size
        summaryRing.centerText = "$done/$total"
        summaryRing.setProgress(if (total == 0) 0f else done.toFloat() / total, animate)
        summaryTitle.text = dayLabel(selected)
        summarySub.text = when {
            total == 0 -> getString(R.string.habit_nothing_today)
            done >= total -> getString(R.string.habit_all_done)
            else -> getString(R.string.habit_day_progress, done, total)
        }
    }

    private fun makeRow(h: Habit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = HabitGlass.card(this@MainActivity, 22f)
            setPadding(habitDp(12), habitDp(12), habitDp(12), habitDp(12))
            layoutParams = lp(top = 10)
            isClickable = true
            isFocusable = true
            minimumHeight = habitDp(72)
        }
        val tile = FrameLayout(this)
        val emoji = TextView(this).apply {
            textSize = 24f
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        tile.addView(emoji, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card.addView(tile, LinearLayout.LayoutParams(habitDp(48), habitDp(48)))

        val col = vertical().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = habitDp(14); marginEnd = habitDp(10)
            }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val name = text(16f, R.font.inter_semibold).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val streakBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(habitDp(7), habitDp(3), habitDp(8), habitDp(3))
            background = GradientDrawable().apply {
                cornerRadius = habitDpf(999f)
                setColor(habitAlpha(STREAK, 0.16f))
            }
        }
        val flame = ImageView(this).apply {
            setImageResource(R.drawable.habit_ic_flame)
            imageTintList = ColorStateList.valueOf(STREAK)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val streakText = text(12f, R.font.inter_bold).apply { setTextColor(STREAK) }
        streakBox.addView(flame, LinearLayout.LayoutParams(habitDp(13), habitDp(13)).apply { marginEnd = habitDp(3) })
        streakBox.addView(streakText)
        top.addView(name)
        top.addView(streakBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = habitDp(6)
        })
        val sub = text(13f, R.font.inter_regular, R.attr.habit_textMuted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = lp(top = 5)
        }
        col.addView(top)
        col.addView(sub)
        card.addView(col)

        val check = HabitCheckButton(this).apply {
            isClickable = true
            isFocusable = true
            habitPressSpring(0.88f)
        }
        card.addView(check, LinearLayout.LayoutParams(habitDp(46), habitDp(46)))

        val row = Row(card, tile, emoji, name, sub, streakBox, streakText, check)
        rows[h.id] = row
        card.habitPressSpring(0.98f)
        card.setOnClickListener { startActivity(HabitDetailActivity.intent(this, h.id)) }
        card.setOnLongClickListener {
            startActivity(EditHabitActivity.intent(this, h.id))
            true
        }
        check.setOnClickListener {
            val habit = HabitStore.habit(this, h.id) ?: return@setOnClickListener
            haptic(check)
            HabitStore.tap(this, habit, selected)
        }
        check.setOnLongClickListener {
            val habit = HabitStore.habit(this, h.id) ?: return@setOnLongClickListener true
            haptic(check)
            if (habit.target > 1) {
                HabitDialogs.numberInput(
                    this, habit.name, HabitStore.count(this, habit.id, selected), 0, Habit.MAX_TARGET * 10,
                    listOf(0, habit.target / 2, habit.target).filter { it >= 0 }.distinct(), habit.unit,
                ) { v -> HabitStore.setCount(this, habit.id, selected, v) }
            } else {
                HabitStore.setCount(this, habit.id, selected, 0)
            }
            true
        }
        return card
    }

    private fun bindRow(r: Row, h: Habit, animate: Boolean) {
        val color = h.colorInt()
        r.tile.background = HabitGlass.iconTile(this, color, 14f)
        r.emoji.text = h.emoji
        r.name.text = h.name
        r.check.color = color
        val counts = HabitStore.counts(this, h.id)
        val count = counts[selected.toEpochDay()] ?: 0
        r.check.setProgress(count, h.target, animate)

        val parts = mutableListOf<String>()
        if (h.target > 1) parts.add(HabitText.count(this, h, count))
        if (h.freq == HabitFreq.WEEKLY) {
            parts.add(getString(R.string.habit_week_progress, HabitStats.doneInWeek(h, counts, selected), h.perWeek))
        } else {
            parts.add(HabitText.frequency(this, h))
        }
        r.sub.text = parts.joinToString(" · ")

        val streak = HabitStats.currentStreak(h, counts, LocalDate.now())
        r.streakBox.visibility = if (streak > 0) View.VISIBLE else View.GONE
        r.streakText.text = streak.toString()
        r.streakBox.contentDescription = HabitText.streak(this, h, streak)

        val done = count >= h.target
        r.name.alpha = if (done) 0.6f else 1f
        r.check.contentDescription = getString(R.string.habit_tap_desc, h.name) +
            if (h.target > 1) ", " + HabitText.count(this, h, count) else ""
        r.check.isSelected = done
    }

    /* ---------------- Empty state ---------------- */

    private fun buildEmpty() {
        val c = card(28f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = lp(top = 22)
            setPadding(habitDp(20), habitDp(26), habitDp(20), habitDp(22))
        }
        c.addView(TextView(this).apply {
            text = "🌱"
            textSize = 46f
            gravity = Gravity.CENTER
            includeFontPadding = false
        })
        c.addView(text(21f, R.font.inter_bold).apply {
            setText(R.string.habit_empty_title)
            gravity = Gravity.CENTER
            layoutParams = lp(top = 14)
        })
        c.addView(text(14f, R.font.inter_regular, R.attr.habit_textMuted).apply {
            setText(R.string.habit_empty_sub)
            gravity = Gravity.CENTER
            setLineSpacing(habitDpf(3f), 1f)
            layoutParams = lp(top = 8)
        })
        val flow = HabitFlowLayout(this).apply { layoutParams = lp(top = 18) }
        HabitTemplates.all.forEachIndexed { i, t ->
            val pill = HabitPills.make(this, t.emoji + "  " + getString(t.nameRes), false, Color.TRANSPARENT)
            pill.setOnClickListener { startActivity(EditHabitActivity.intent(this, template = i)) }
            flow.addView(pill)
        }
        c.addView(flow)
        val custom = text(16f, R.font.inter_semibold).apply {
            setText(R.string.habit_empty_custom)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = HabitGlass.accentPill(this@MainActivity)
            setPadding(habitDp(22), 0, habitDp(22), 0)
            isClickable = true
            isFocusable = true
            habitPressSpring(0.95f)
            setOnClickListener { startActivity(EditHabitActivity.intent(this@MainActivity)) }
        }
        c.addView(custom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, habitDp(50)).apply {
            topMargin = habitDp(20)
        })
        emptyBox.addView(c)
    }

    /* ---------------- Statistics tab ---------------- */

    private fun buildStats(animate: Boolean) {
        statsBox.removeAllViews()
        val habits = HabitStore.habits(this)
        val archived = HabitStore.archived(this)
        if (habits.isEmpty() && archived.isEmpty()) {
            statsBox.addView(text(15f, R.font.inter_medium, R.attr.habit_textMuted).apply {
                setText(R.string.habit_stats_empty)
                gravity = Gravity.CENTER
                layoutParams = lp(top = 40)
            })
            return
        }
        val today = LocalDate.now()
        val counts = habits.associate { it.id to HabitStore.counts(this, it.id) }
        val summaries = habits.associate { it.id to HabitStats.summary(it, counts[it.id] ?: emptyMap(), today) }

        // Overview tiles
        statsBox.addView(sectionTitle(R.string.habit_stats_overview, 22))
        val (planned, _) = sections(habits, today)
        val doneToday = planned.count { HabitStats.isDone(it, counts[it.id] ?: emptyMap(), today) }
        var weekSum = 0f
        var weekDays = 0
        var d = HabitStats.weekStart(today)
        while (!d.isAfter(today)) {
            val v = HabitStats.overallDay(habits, counts, d)
            if (v >= 0f) { weekSum += v; weekDays++ }
            d = d.plusDays(1)
        }
        val weekPct = if (weekDays == 0) 0 else (weekSum / weekDays * 100f).roundToInt()
        val bestHabit = habits.maxByOrNull { summaries[it.id]?.bestStreak ?: 0 }
        val best = bestHabit?.let { summaries[it.id]?.bestStreak } ?: 0
        val bestText = if (bestHabit?.freq == HabitFreq.WEEKLY)
            resources.getQuantityString(R.plurals.habit_weeks, best, best)
        else resources.getQuantityString(R.plurals.habit_days, best, best)
        val rate = if (habits.isEmpty()) 0 else summaries.values.map { it.rate30 }.average().roundToInt()

        val grid = vertical()
        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = lp(top = 10) }
        r1.addView(statTile(R.drawable.habit_ic_check, R.string.habit_stats_today, "$doneToday/${planned.size}", true))
        r1.addView(statTile(R.drawable.habit_ic_clock, R.string.habit_stats_week, pct(weekPct), false))
        r2.addView(statTile(R.drawable.habit_ic_flame, R.string.habit_stats_best, bestText, true))
        r2.addView(statTile(R.drawable.habit_ic_bolt, R.string.habit_stats_rate, pct(rate), false))
        grid.addView(r1)
        grid.addView(r2)
        statsBox.addView(grid)

        // All-habits heat map
        if (habits.isNotEmpty()) {
            val weeks = 17
            val firstAll = habits.minOf { HabitStats.firstDay(it, counts[it.id] ?: emptyMap()).toEpochDay() }
            val hm = card()
            hm.layoutParams = lp(top = 14)
            hm.addView(text(17f, R.font.inter_semibold).apply { setText(R.string.habit_stats_heatmap) })
            hm.addView(text(13f, R.font.inter_regular, R.attr.habit_textMuted).apply {
                text = getString(R.string.habit_stats_heatmap_sub, weeks)
                layoutParams = lp(top = 4)
            })
            val map = HabitHeatmapView(this).apply {
                this.weeks = weeks
                setValues(today) { day ->
                    if (day.toEpochDay() < firstAll) -1f else HabitStats.overallDay(habits, counts, day)
                }
            }
            hm.addView(map, lp(top = 14))
            hm.addView(legend())
            statsBox.addView(hm)

            // Last 7 days
            val bars = card().apply { layoutParams = lp(top = 14) }
            bars.addView(text(17f, R.font.inter_semibold).apply { setText(R.string.habit_stats_week_chart) })
            val names = HabitText.weekdayShort(this)
            val values = FloatArray(7) { i ->
                val day = today.minusDays((6 - i).toLong())
                HabitStats.overallDay(habits, counts, day).coerceAtLeast(0f)
            }
            val labels = (0 until 7).map { i -> names[today.minusDays((6 - i).toLong()).dayOfWeek.value - 1] }
            val chart = HabitBarsView(this)
            chart.setData(values, labels, animate)
            chart.contentDescription = labels.indices.joinToString(", ") { labels[it] + " " + pct((values[it] * 100).roundToInt()) }
            bars.addView(chart, lp(top = 10))
            statsBox.addView(bars)
        }

        // Per habit
        statsBox.addView(sectionTitle(R.string.habit_stats_per_habit, 24))
        val list = card(24f).apply { setPadding(habitDp(6), habitDp(6), habitDp(6), habitDp(6)) }
        habits.forEach { h -> list.addView(habitStatRow(h, summaries[h.id]!!, false)) }
        if (archived.isNotEmpty()) {
            list.addView(text(12f, R.font.inter_semibold, R.attr.habit_textMuted).apply {
                text = getString(R.string.habit_archived_count, archived.size).uppercase(locale)
                letterSpacing = 0.05f
                setPadding(habitDp(12), habitDp(14), habitDp(12), habitDp(4))
            })
            archived.forEach { h ->
                list.addView(habitStatRow(h, HabitStats.summary(h, HabitStore.counts(this, h.id), today), true))
            }
        }
        statsBox.addView(list)
    }

    private fun pct(v: Int): String =
        if (locale.language == "tr") "%$v" else "$v%"

    private fun statTile(icon: Int, label: Int, value: String, first: Boolean): View {
        val tile = card(22f).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (first) marginEnd = habitDp(5) else marginStart = habitDp(5)
            }
            setPadding(habitDp(14), habitDp(14), habitDp(14), habitDp(14))
        }
        val accent = if (icon == R.drawable.habit_ic_flame) STREAK else habitColor(R.attr.habit_accent, Color.BLUE)
        val img = ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = habitDpf(9f); setColor(accent) }
            setPadding(habitDp(6), habitDp(6), habitDp(6), habitDp(6))
        }
        tile.addView(img, LinearLayout.LayoutParams(habitDp(30), habitDp(30)))
        tile.addView(text(22f, R.font.inter_bold).apply {
            text = value
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            fontFeatureSettings = "tnum"
            layoutParams = lp(top = 12)
        })
        tile.addView(text(12f, R.font.inter_medium, R.attr.habit_textMuted).apply {
            setText(label)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = lp(top = 4)
        })
        tile.contentDescription = getString(label) + ": " + value
        return tile
    }

    private fun legend(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            layoutParams = lp(top = 10)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val accent = habitColor(R.attr.habit_accent, Color.BLUE)
        row.addView(text(11f, R.font.inter_medium, R.attr.habit_textMuted).apply { setText(R.string.habit_stats_less) })
        listOf(-1f, 0.3f, 0.55f, 0.8f, 1f).forEach { a ->
            val v = View(this)
            v.background = GradientDrawable().apply {
                cornerRadius = habitDpf(3f)
                setColor(if (a < 0f) habitColor(R.attr.habit_trackFill, 0x14000000) else habitAlpha(accent, a))
            }
            row.addView(v, LinearLayout.LayoutParams(habitDp(11), habitDp(11)).apply { marginStart = habitDp(4) })
        }
        row.addView(text(11f, R.font.inter_medium, R.attr.habit_textMuted).apply {
            setText(R.string.habit_stats_more)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = habitDp(6)
            }
        })
        return row
    }

    private fun habitStatRow(h: Habit, s: com.dragony.aliskanliktakibi.data.HabitSummary, archived: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(habitDp(10), habitDp(10), habitDp(10), habitDp(10))
            isClickable = true
            isFocusable = true
            alpha = if (archived) 0.6f else 1f
            habitPressSpring(0.98f)
            setOnClickListener { startActivity(HabitDetailActivity.intent(this@MainActivity, h.id)) }
        }
        val tile = TextView(this).apply {
            text = h.emoji
            textSize = 18f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = HabitGlass.iconTile(this@MainActivity, h.colorInt(), 11f)
        }
        row.addView(tile, LinearLayout.LayoutParams(habitDp(38), habitDp(38)))
        val col = vertical().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = habitDp(12); marginEnd = habitDp(10)
            }
        }
        col.addView(text(15f, R.font.inter_semibold).apply {
            text = h.name
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        // thin rate bar
        val track = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = habitDpf(999f)
                setColor(habitColor(R.attr.habit_trackFill, 0x14000000))
            }
            layoutParams = lp(h = habitDp(6), top = 8)
        }
        val fill = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = habitDpf(999f)
                setColor(h.colorInt())
            }
        }
        track.addView(fill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        track.post {
            val w = (track.width * s.rate30 / 100f).roundToInt()
            fill.layoutParams = FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        col.addView(track)
        row.addView(col)
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        right.addView(text(15f, R.font.inter_bold).apply {
            text = pct(s.rate30)
            gravity = Gravity.END
            fontFeatureSettings = "tnum"
            maxLines = 1
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        right.addView(text(12f, R.font.inter_medium, R.attr.habit_textMuted).apply {
            text = "🔥 " + s.currentStreak
            gravity = Gravity.END
            maxLines = 1
            layoutParams = lp(w = ViewGroup.LayoutParams.WRAP_CONTENT, top = 4)
        })
        row.addView(right)
        row.contentDescription = h.name + ", " + getString(R.string.habit_stats_rate) + " " + pct(s.rate30) +
            ", " + HabitText.streak(this, h, s.currentStreak)
        return row
    }

    /* ---------------- Notifications ---------------- */

    private fun maybeAskNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        if (HabitPrefs.askedNotif(this) || !HabitNotifier.needsPermission(this)) return
        if (HabitStore.habits(this).none { it.remindersOn && it.reminders.isNotEmpty() }) return
        HabitPrefs.setAskedNotif(this)
        Toast.makeText(this, R.string.habit_notif_permission, Toast.LENGTH_LONG).show()
        askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private companion object {
        const val K_TAB = "tab"
        const val K_DAY = "day"
        val STREAK = 0xFFFF9500.toInt()
    }
}
