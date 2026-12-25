package com.dragony.aliskanliktakibi.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.Habit
import com.dragony.aliskanliktakibi.data.HabitStats
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.min

/**
 * One month of a habit, Monday first. Done days are filled circles in the habit color,
 * started days show a progress arc, planned days that were missed a faint ring. Days in the
 * future and before the habit started can't be tapped.
 */
class HabitMonthView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var onDayClick: ((LocalDate) -> Unit)? = null

    private var habit: Habit? = null
    private var counts: Map<Long, Int> = emptyMap()
    var month: YearMonth = YearMonth.now()
        private set
    private var today: LocalDate = LocalDate.now()
    private var first: LocalDate = LocalDate.now()

    private val headerH = context.habitDpf(26f)
    private val rowH = context.habitDpf(46f)
    private val primary = context.habitColor(R.attr.habit_textPrimary, Color.BLACK)
    private val muted = context.habitColor(R.attr.habit_textMuted, Color.GRAY)
    private val trackColor = context.habitColor(R.attr.habit_trackFill, 0x14000000)
    private val accent = context.habitColor(R.attr.habit_accent, Color.BLUE)

    private val num = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = context.habitDpf(12f)
        typeface = context.habitFont(R.font.inter_semibold)
        color = muted
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val oval = RectF()
    private var downDay: LocalDate? = null

    fun bind(habit: Habit, counts: Map<Long, Int>, month: YearMonth, today: LocalDate) {
        val rowsBefore = rows()
        this.habit = habit
        this.counts = counts
        this.month = month
        this.today = today
        this.first = HabitStats.firstDay(habit, counts)
        if (rows() != rowsBefore) requestLayout()
        invalidate()
        contentDescription = month.toString()
    }

    private fun lead(): Int = month.atDay(1).dayOfWeek.value - 1

    private fun rows(): Int = (lead() + month.lengthOfMonth() + 6) / 7

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (headerH + rows() * rowH).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    private fun dayAt(x: Float, y: Float): LocalDate? {
        if (y < headerH) return null
        val col = (x / (width / 7f)).toInt().coerceIn(0, 6)
        val row = ((y - headerH) / rowH).toInt()
        val index = row * 7 + col - lead()
        if (index < 0 || index >= month.lengthOfMonth()) return null
        return month.atDay(index + 1)
    }

    private fun clickable(day: LocalDate): Boolean = !day.isAfter(today)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downDay = dayAt(event.x, event.y)?.takeIf { clickable(it) }
                return downDay != null
            }
            MotionEvent.ACTION_UP -> {
                val d = dayAt(event.x, event.y)
                if (d != null && d == downDay) {
                    performClick()
                    onDayClick?.invoke(d)
                }
                downDay = null
                return true
            }
            MotionEvent.ACTION_CANCEL -> downDay = null
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        val h = habit ?: return
        val colW = width / 7f
        val names = HabitText.weekdayShort(context)
        for (i in 0 until 7) canvas.drawText(names[i], colW * i + colW / 2f, headerH - context.habitDpf(10f), head)

        val color = h.colorInt()
        val r = min(colW, rowH) / 2f - context.habitDpf(5f)
        val stroke = context.habitDpf(3f)
        val lead = lead()
        for (d in 1..month.lengthOfMonth()) {
            val day = month.atDay(d)
            val idx = lead + d - 1
            val cx = colW * (idx % 7) + colW / 2f
            val cy = headerH + rowH * (idx / 7) + rowH / 2f
            val count = counts[day.toEpochDay()] ?: 0
            val done = count >= h.target
            val future = day.isAfter(today)
            val before = day.isBefore(first)
            val planned = h.isScheduled(day)

            if (done) {
                fill.color = color
                canvas.drawCircle(cx, cy, r, fill)
            } else if (count > 0) {
                ring.strokeWidth = stroke
                ring.color = habitAlpha(color, 0.25f)
                canvas.drawCircle(cx, cy, r - stroke / 2f, ring)
                ring.color = color
                oval.set(cx - r + stroke / 2f, cy - r + stroke / 2f, cx + r - stroke / 2f, cy + r - stroke / 2f)
                canvas.drawArc(oval, -90f, 360f * count / h.target, false, ring)
            } else if (!future && !before && planned && day != today) {
                ring.strokeWidth = context.habitDpf(1.5f)
                ring.color = trackColor
                canvas.drawCircle(cx, cy, r - stroke / 2f, ring)
            }

            num.textSize = context.habitDpf(14f)
            num.typeface = context.habitFont(if (day == today) R.font.inter_bold else R.font.inter_medium)
            num.color = when {
                done -> Color.WHITE
                future || before -> habitAlpha(muted, 0.5f)
                !planned -> muted
                else -> primary
            }
            canvas.drawText(d.toString(), cx, cy - (num.descent() + num.ascent()) / 2f, num)
            if (day == today && !done) {
                fill.color = accent
                canvas.drawCircle(cx, cy + r - context.habitDpf(3f), context.habitDpf(2.2f), fill)
            }
        }
    }
}
