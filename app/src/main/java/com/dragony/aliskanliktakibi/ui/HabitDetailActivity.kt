package com.dragony.aliskanliktakibi.ui

import android.content.Context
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.Habit
import com.dragony.aliskanliktakibi.data.HabitFreq
import com.dragony.aliskanliktakibi.data.HabitStats
import com.dragony.aliskanliktakibi.data.HabitStore
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One habit in depth: streaks, 30-day rate, a heat map, a month calendar to fix days, the note. */
class HabitDetailActivity : HabitBaseActivity(), HabitStore.Listener {

    companion object {
        const val EXTRA_ID = "habit_id"
        private const val K_MONTH = "month"

        fun intent(ctx: Context, id: String): Intent =
            Intent(ctx, HabitDetailActivity::class.java).putExtra(EXTRA_ID, id)
    }

    private lateinit var id: String
    private lateinit var content: LinearLayout
    private lateinit var tile: TextView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var badge: TextView
    private val tileValues = arrayOfNulls<TextView>(4)
    private val tileLabels = arrayOfNulls<TextView>(4)
    private lateinit var heatmap: HabitHeatmapView
    private lateinit var monthTitle: TextView
    private lateinit var monthView: HabitMonthView
    private lateinit var prev: ImageView
    private lateinit var next: ImageView
    private lateinit var weekCard: LinearLayout
    private lateinit var weekText: TextView
    private lateinit var weekDots: LinearLayout
    private lateinit var noteCard: LinearLayout
    private lateinit var noteText: TextView
    private var month: YearMonth = YearMonth.now()

    private val locale: Locale get() = resources.configuration.locales[0]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        savedInstanceState?.getString(K_MONTH)?.let { runCatching { month = YearMonth.parse(it) } }

        val root = FrameLayout(this)
        root.addView(HabitBlobsView(this), FrameLayout.LayoutParams(-1, -1))
        val scroll = NestedScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
        }
        content = vertical()
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        val side = habitDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            content.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom + habitDp(30))
            insets
        }
        build()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(K_MONTH, month.toString())
    }

    override fun onStart() {
        super.onStart()
        HabitStore.addListener(this)
        refresh()
    }

    override fun onStop() {
        HabitStore.removeListener(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (HabitStore.habit(this, id) == null) finish()
    }

    override fun onHabitsChanged() {
        runOnUiThread { if (!isFinishing) refresh() }
    }

    /* ---------------- Views ---------------- */

    private fun vertical(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = habitDp(top) }

    private fun text(size: Float, font: Int, colorAttr: Int = R.attr.habit_textPrimary): TextView = TextView(this).apply {
        textSize = size
        typeface = habitFont(font)
        includeFontPadding = false
        setTextColor(habitColor(colorAttr, Color.BLACK))
    }

    private fun card(): LinearLayout = vertical().apply {
        background = HabitGlass.card(this@HabitDetailActivity, 24f)
        setPadding(habitDp(16), habitDp(16), habitDp(16), habitDp(16))
    }

    private fun circleButton(icon: Int, desc: Int, onTap: () -> Unit): ImageView = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(habitColor(R.attr.habit_textPrimary, Color.BLACK))
        setPadding(habitDp(11), habitDp(11), habitDp(11), habitDp(11))
        background = HabitGlass.circle(this@HabitDetailActivity)
        contentDescription = getString(desc)
        isClickable = true
        isFocusable = true
        habitPressSpring(0.9f)
        setOnClickListener { onTap() }
    }

    private fun build() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(circleButton(R.drawable.habit_ic_back, R.string.habit_back) { finish() },
            LinearLayout.LayoutParams(habitDp(44), habitDp(44)))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(circleButton(R.drawable.habit_ic_pencil, R.string.habit_edit) {
            startActivity(EditHabitActivity.intent(this, id))
        }, LinearLayout.LayoutParams(habitDp(44), habitDp(44)))
        content.addView(bar, lp(top = 8))

        // Hero
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tile = TextView(this).apply {
            textSize = 34f
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        hero.addView(tile, LinearLayout.LayoutParams(habitDp(72), habitDp(72)))
        val col = vertical()
        title = text(26f, R.font.inter_bold).apply {
            letterSpacing = -0.02f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitle = text(14f, R.font.inter_regular, R.attr.habit_textMuted).apply {
            setLineSpacing(habitDpf(2f), 1f)
        }
        badge = text(12f, R.font.inter_semibold, R.attr.habit_textMuted).apply {
            setText(R.string.habit_detail_archived)
            setPadding(habitDp(10), habitDp(4), habitDp(10), habitDp(4))
            background = HabitGlass.pill(this@HabitDetailActivity)
        }
        col.addView(title)
        col.addView(subtitle, lp(top = 6))
        col.addView(badge, lp(w = ViewGroup.LayoutParams.WRAP_CONTENT, top = 8))
        hero.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = habitDp(16)
        })
        content.addView(hero, lp(top = 18))

        // Stat tiles 2 x 2
        val icons = intArrayOf(R.drawable.habit_ic_flame, R.drawable.habit_ic_bolt, R.drawable.habit_ic_check, R.drawable.habit_ic_tick)
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                val i = r * 2 + c
                val t = card().apply { setPadding(habitDp(14), habitDp(14), habitDp(14), habitDp(14)) }
                val color = if (i == 0) STREAK else habitColor(R.attr.habit_accent, Color.BLUE)
                t.addView(ImageView(this).apply {
                    setImageResource(icons[i])
                    imageTintList = ColorStateList.valueOf(Color.WHITE)
                    background = GradientDrawable().apply { cornerRadius = habitDpf(9f); setColor(color) }
                    setPadding(habitDp(6), habitDp(6), habitDp(6), habitDp(6))
                }, LinearLayout.LayoutParams(habitDp(30), habitDp(30)))
                val v = text(22f, R.font.inter_bold).apply {
                    fontFeatureSettings = "tnum"
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val l = text(12f, R.font.inter_medium, R.attr.habit_textMuted).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                t.addView(v, lp(top = 12))
                t.addView(l, lp(top = 4))
                tileValues[i] = v
                tileLabels[i] = l
                row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (c == 0) marginEnd = habitDp(5) else marginStart = habitDp(5)
                })
            }
            content.addView(row, lp(top = if (r == 0) 22 else 10))
        }

        // This week (weekly habits)
        weekCard = card()
        weekText = text(16f, R.font.inter_semibold)
        weekDots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        weekCard.addView(weekText)
        weekCard.addView(weekDots, lp(top = 12))
        content.addView(weekCard, lp(top = 14))

        // Heat map
        val hm = card()
        hm.addView(text(17f, R.font.inter_semibold).apply { text = getString(R.string.habit_stats_heatmap_sub, WEEKS) })
        heatmap = HabitHeatmapView(this).apply {
            weeks = WEEKS
            onDayClick = { day ->
                month = YearMonth.from(day)
                refresh()
            }
        }
        hm.addView(heatmap, lp(top = 14))
        content.addView(hm, lp(top = 14))

        // Month calendar
        val cal = card()
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        monthTitle = text(17f, R.font.inter_semibold)
        head.addView(monthTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        prev = circleButton(R.drawable.habit_detail_ic_chevron_left, R.string.habit_detail_prev) {
            month = month.minusMonths(1); refresh()
        }
        next = circleButton(R.drawable.habit_detail_ic_chevron_right, R.string.habit_detail_next) {
            month = month.plusMonths(1); refresh()
        }
        head.addView(prev, LinearLayout.LayoutParams(habitDp(38), habitDp(38)))
        head.addView(next, LinearLayout.LayoutParams(habitDp(38), habitDp(38)).apply { marginStart = habitDp(8) })
        cal.addView(head)
        cal.addView(text(13f, R.font.inter_regular, R.attr.habit_textMuted).apply {
            setText(R.string.habit_detail_calendar_hint)
        }, lp(top = 4))
        monthView = HabitMonthView(this)
        monthView.onDayClick = { day -> onDay(day) }
        cal.addView(monthView, lp(top = 12))
        content.addView(cal, lp(top = 14))

        // Note
        noteCard = card()
        noteCard.addView(text(13f, R.font.inter_semibold, R.attr.habit_textMuted).apply {
            text = getString(R.string.habit_detail_note).uppercase(locale)
            letterSpacing = 0.06f
        })
        noteText = text(15f, R.font.inter_regular).apply { setLineSpacing(habitDpf(3f), 1f) }
        noteCard.addView(noteText, lp(top = 8))
        content.addView(noteCard, lp(top = 14))
    }

    private fun onDay(day: LocalDate) {
        val h = HabitStore.habit(this, id) ?: return
        if (day.isAfter(LocalDate.now())) {
            Toast.makeText(this, R.string.habit_future_day, Toast.LENGTH_SHORT).show()
            return
        }
        monthView.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
        if (h.target <= 1) {
            HabitStore.tap(this, h, day)
        } else {
            val dateText = day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale))
            HabitDialogs.numberInput(
                this, dateText, HabitStore.count(this, h.id, day), 0, Habit.MAX_TARGET * 10,
                listOf(0, h.target / 2, h.target).distinct(), h.unit,
            ) { v -> HabitStore.setCount(this, h.id, day, v) }
        }
    }

    /* ---------------- Data ---------------- */

    private fun refresh() {
        val h = HabitStore.habit(this, id) ?: return
        val today = LocalDate.now()
        val counts = HabitStore.counts(this, h.id)
        val s = HabitStats.summary(h, counts, today)
        val color = h.colorInt()

        tile.text = h.emoji
        tile.background = HabitGlass.iconTile(this, color, 20f)
        title.text = h.name
        val parts = mutableListOf(HabitText.frequency(this, h))
        if (h.target > 1) {
            parts.add(getString(R.string.habit_detail_goal, h.target, if (h.unit.isBlank()) "" else " " + h.unit))
        }
        if (h.remindersOn && h.reminders.isNotEmpty()) {
            parts.add(getString(R.string.habit_detail_reminders, h.reminders.joinToString(", ") { HabitText.time(it) }))
        }
        subtitle.text = parts.joinToString(" · ")
        badge.visibility = if (h.archived) View.VISIBLE else View.GONE

        val unitPlural = { n: Int ->
            if (s.streakInWeeks) resources.getQuantityString(R.plurals.habit_weeks, n, n)
            else resources.getQuantityString(R.plurals.habit_days, n, n)
        }
        tileValues[0]?.text = unitPlural(s.currentStreak)
        tileLabels[0]?.setText(R.string.habit_detail_current)
        tileValues[1]?.text = unitPlural(s.bestStreak)
        tileLabels[1]?.setText(R.string.habit_detail_best)
        tileValues[2]?.text = if (locale.language == "tr") "%" + s.rate30 else "${s.rate30}%"
        tileLabels[2]?.setText(R.string.habit_detail_rate)
        if (h.target > 1) {
            tileValues[3]?.text = s.totalCount.toString()
            tileLabels[3]?.text = if (h.unit.isBlank()) getString(R.string.habit_detail_total_count, "").trim()
            else getString(R.string.habit_detail_total_count, h.unit)
        } else {
            tileValues[3]?.text = s.doneDays.toString()
            tileLabels[3]?.setText(R.string.habit_detail_total)
        }

        // This week
        if (h.freq == HabitFreq.WEEKLY) {
            weekCard.visibility = View.VISIBLE
            val done = HabitStats.doneInWeek(h, counts, today)
            weekText.text = getString(R.string.habit_detail_this_week) + " · " + "$done/${h.perWeek}"
            weekDots.removeAllViews()
            for (i in 0 until h.perWeek) {
                val dot = View(this)
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (i < done) setColor(color) else {
                        setColor(Color.TRANSPARENT)
                        setStroke(habitDp(2), habitAlpha(color, 0.35f))
                    }
                }
                weekDots.addView(dot, LinearLayout.LayoutParams(habitDp(22), habitDp(22)).apply { marginEnd = habitDp(8) })
            }
        } else {
            weekCard.visibility = View.GONE
        }

        // Heat map
        val first = HabitStats.firstDay(h, counts)
        heatmap.baseColor = color
        heatmap.setValues(today) { day ->
            if (day.isBefore(first)) -1f else HabitStats.dayProgress(h, counts, day)
        }

        // Calendar
        val firstMonth = YearMonth.from(first)
        val thisMonth = YearMonth.from(today)
        if (month.isAfter(thisMonth)) month = thisMonth
        val earliest = if (firstMonth.isBefore(thisMonth.minusMonths(24))) firstMonth else thisMonth.minusMonths(24)
        if (month.isBefore(earliest)) month = earliest
        monthTitle.text = month.atDay(1).format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
            .replaceFirstChar { it.titlecase(locale) }
        next.isEnabled = month.isBefore(thisMonth)
        next.alpha = if (next.isEnabled) 1f else 0.35f
        prev.isEnabled = month.isAfter(earliest)
        prev.alpha = if (prev.isEnabled) 1f else 0.35f
        monthView.bind(h, counts, month, today)
        monthView.contentDescription = monthTitle.text

        noteCard.visibility = if (h.note.isBlank()) View.GONE else View.VISIBLE
        noteText.text = h.note
    }

    private val STREAK = 0xFFFF9500.toInt()
    private val WEEKS = 17
}
