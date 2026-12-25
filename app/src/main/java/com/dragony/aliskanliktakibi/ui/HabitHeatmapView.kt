package com.dragony.aliskanliktakibi.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.annotation.ColorInt
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.HabitStats
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * GitHub-style contribution grid: one column per week (oldest on the left, the current week on
 * the right), rows Monday..Sunday. Small month names sit above the column where a month starts,
 * and three weekday letters (Mon, Wed, Fri) on the left. Cells are square and sized from the
 * width (capped), so the view's height wraps the grid.
 *
 * Values: -1 = not counted (faint cell), 0 = nothing done (track color), 0..1 = [baseColor] at
 * rising alpha. Future days of the current week are not drawn. Today gets a thin ring.
 */
class HabitHeatmapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Number of week columns. */
    var weeks: Int = DEFAULT_WEEKS
        set(v) {
            val n = v.coerceIn(1, MAX_WEEKS)
            if (n == field) return
            field = n
            val t = today
            val fn = valueFn
            if (t != null && fn != null) rebuild(t, fn, animate = false)
            requestLayout()
            invalidate()
        }

    /** Color of done cells; lower values use it at a lower alpha. */
    @ColorInt
    var baseColor: Int = context.habitColor(R.attr.habit_accent, Color.BLUE)
        set(v) {
            if (field == v) return
            field = v
            val t = today
            val fn = valueFn
            if (t != null && fn != null) rebuild(t, fn, animate = true) else invalidate()
        }

    /** Called with the day of a tapped cell. Setting it makes the view clickable. */
    var onDayClick: ((LocalDate) -> Unit)? = null
        set(v) {
            field = v
            isClickable = v != null
            isFocusable = v != null
        }

    /** When true (default) [setValues] writes a short summary into the content description. */
    var autoDescription: Boolean = true

    private var today: LocalDate? = null
    private var firstMonday: LocalDate? = null
    private var todayIndex = -1
    private var valueFn: ((LocalDate) -> Float)? = null
    private var vals = FloatArray(0)
    private var fromColors = IntArray(0)
    private var toColors = IntArray(0)
    private var mix = 1f
    private var appear = 1f
    private var hasValues = false
    private var mixAnim: ValueAnimator? = null
    private var appearAnim: ValueAnimator? = null

    private val trackColor = context.habitColor(R.attr.habit_trackFill, 0x14000000)
    private val emptyColor = scaleAlpha(trackColor, 0.45f)
    private val ringColor = context.habitColor(R.attr.habit_textPrimary, Color.BLACK)
    private val labelColor = context.habitColor(R.attr.habit_textMuted, Color.GRAY)
    private val locale: Locale = context.resources.configuration.locales.let {
        if (it.isEmpty()) Locale.getDefault() else it.get(0)
    }
    private val dayNames: Array<String> = HabitText.weekdayShort(context)

    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.habitDpf(1.5f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = labelColor
        textSize = context.habitSpf(10f)
        typeface = context.habitFont(R.font.inter_medium)
    }
    private val fm = Paint.FontMetrics()
    private val rect = RectF()

    private val gap = context.habitDpf(3f)
    private val corner = context.habitDpf(3.5f)
    private val maxCell = context.habitDpf(22f)
    private val minCell = context.habitDpf(5f)
    private val labelGap = context.habitDpf(6f)
    private val monthGap = context.habitDpf(6f)
    private val labelSpacing = context.habitDpf(6f)

    // Layout, worked out in ensureLayout()
    private var cell = 0f
    private var gridLeft = 0f
    private var gridTop = 0f
    private var layoutW = -1
    private var layoutWeeks = -1

    // Touch
    private var downIndex = -1
    private var pressedIndex = -1
    private var pendingClick: LocalDate? = null

    init {
        // room for the ring around today's cell, so it isn't cut at the right edge
        val pad = context.habitDp(4)
        setPadding(pad, pad, pad, pad)
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /**
     * Sets the values of every visible day. [value] is asked once per day up to [today]:
     * -1 = not counted (faint empty cell), 0f..1f = intensity.
     */
    fun setValues(today: LocalDate, value: (LocalDate) -> Float) {
        rebuild(today, value, animate = true)
    }

    /* ---------------- Data ---------------- */

    private fun rebuild(t: LocalDate, fn: (LocalDate) -> Float, animate: Boolean) {
        val n = weeks * 7
        val monday = HabitStats.weekStart(t).minusWeeks((weeks - 1).toLong())
        val newVals = FloatArray(n)
        val newColors = IntArray(n)
        val tIndex = (t.toEpochDay() - monday.toEpochDay()).toInt()
        for (i in 0 until n) {
            if (i > tIndex) {
                newVals[i] = Float.NaN
                newColors[i] = Color.TRANSPARENT
                continue
            }
            val v = fn(monday.plusDays(i.toLong()))
            newVals[i] = v
            newColors[i] = colorFor(v)
        }
        val sameGrid = hasValues && monday == firstMonday && toColors.size == n
        val current = if (sameGrid) IntArray(n) { blend(fromColors[it], toColors[it], mix) } else null

        today = t
        firstMonday = monday
        todayIndex = tIndex
        valueFn = fn
        vals = newVals

        mixAnim?.cancel()
        if (current != null && animate && !current.contentEquals(newColors)) {
            fromColors = current
            toColors = newColors
            mix = 0f
            mixAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    mix = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            fromColors = newColors
            toColors = newColors
            mix = 1f
        }

        val firstTime = !hasValues
        hasValues = true
        if (firstTime && animate) startAppear()
        if (autoDescription) updateDescription()
        invalidate()
    }

    @ColorInt
    private fun colorFor(v: Float): Int = when {
        v.isNaN() -> Color.TRANSPARENT
        v < 0f -> emptyColor
        v == 0f -> trackColor
        else -> scaleAlpha(baseColor, 0.25f + 0.75f * v.coerceIn(0f, 1f))
    }

    private fun startAppear() {
        appearAnim?.cancel()
        appear = 0f
        appearAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 720L
            interpolator = LinearInterpolator()
            addUpdateListener {
                appear = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun updateDescription() {
        var full = 0
        var partial = 0
        for (v in vals) {
            if (v.isNaN() || v <= 0f) continue
            if (v >= 1f) full++ else partial++
        }
        contentDescription = context.getString(R.string.habit_detail_heatmap_desc, weeks, full, partial)
    }

    /* ---------------- Layout ---------------- */

    private fun labelColumnWidth(): Float {
        var w = 0f
        for (row in LABEL_ROWS) w = max(w, textPaint.measureText(dayNames.getOrElse(row) { "" }))
        return w + labelGap
    }

    private fun monthRowHeight(): Float {
        textPaint.getFontMetrics(fm)
        return (fm.descent - fm.ascent) + monthGap
    }

    private fun naturalWidth(c: Float): Float =
        paddingLeft + paddingRight + labelColumnWidth() + weeks * c + (weeks - 1) * gap

    private fun cellFor(width: Int): Float {
        val avail = width - paddingLeft - paddingRight - labelColumnWidth()
        return ((avail - (weeks - 1) * gap) / weeks).coerceIn(minCell, maxCell)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val size = MeasureSpec.getSize(widthMeasureSpec)
        val w: Int
        val c: Float
        when (mode) {
            MeasureSpec.UNSPECIFIED -> {
                c = maxCell
                w = ceil(naturalWidth(c)).toInt()
            }
            MeasureSpec.AT_MOST -> {
                c = cellFor(size)
                w = min(size, ceil(naturalWidth(c)).toInt())
            }
            else -> {
                c = cellFor(size)
                w = size
            }
        }
        val h = paddingTop + paddingBottom + monthRowHeight() + 7 * c + 6 * gap
        setMeasuredDimension(w, resolveSize(ceil(h).toInt(), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutW = -1
    }

    private fun ensureLayout() {
        if (layoutW == width && layoutWeeks == weeks) return
        layoutW = width
        layoutWeeks = weeks
        val labelW = labelColumnWidth()
        cell = cellFor(width)
        val gridW = weeks * cell + (weeks - 1) * gap
        val inner = (width - paddingLeft - paddingRight).toFloat()
        val left = paddingLeft + max(0f, (inner - labelW - gridW) / 2f)
        gridLeft = left + labelW
        gridTop = paddingTop + monthRowHeight()
    }

    /* ---------------- Drawing ---------------- */

    /** 0..1 entrance progress of a column: columns fade in from left to right. */
    private fun appearFor(col: Int): Float {
        if (appear >= 1f) return 1f
        val spread = 0.6f
        val frac = if (weeks <= 1) 0f else col.toFloat() / (weeks - 1)
        val raw = (appear * (1f + spread) - spread * frac).coerceIn(0f, 1f)
        return 1f - (1f - raw) * (1f - raw)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val monday = firstMonday ?: return
        ensureLayout()
        if (cell <= 0f) return
        val step = cell + gap

        // Weekday letters (Mon, Wed, Fri)
        textPaint.getFontMetrics(fm)
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = labelColor
        for (row in LABEL_ROWS) {
            val name = dayNames.getOrElse(row) { "" }
            val cy = gridTop + row * step + cell / 2f
            canvas.drawText(name, gridLeft - labelGap, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        }

        // Month names above the column where a month starts
        drawMonthLabels(canvas, monday, step)

        // Cells
        val n = min(toColors.size, fromColors.size)
        for (i in 0 until n) {
            if (i > todayIndex) continue
            val col = i / 7
            val row = i % 7
            val local = appearFor(col)
            if (local <= 0f) continue
            val color = blend(fromColors[i], toColors[i], mix)
            val x = gridLeft + col * step
            val y = gridTop + row * step
            var scale = 0.55f + 0.45f * local
            if (i == pressedIndex) scale *= 0.78f
            val inset = cell * (1f - scale) / 2f
            rect.set(x + inset, y + inset, x + cell - inset, y + cell - inset)
            cellPaint.color = scaleAlpha(color, local)
            canvas.drawRoundRect(rect, corner * scale, corner * scale, cellPaint)

            if (i == todayIndex) {
                val out = ringPaint.strokeWidth * 0.5f + context.habitDpf(1f)
                rect.set(x - out, y - out, x + cell + out, y + cell + out)
                ringPaint.color = scaleAlpha(ringColor, 0.85f * local)
                canvas.drawRoundRect(rect, corner + out, corner + out, ringPaint)
            }
        }
    }

    private fun drawMonthLabels(canvas: Canvas, monday: LocalDate, step: Float) {
        val t = today ?: return
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.getFontMetrics(fm)
        val baseline = paddingTop - fm.ascent
        val starts = ArrayList<Int>()
        for (col in 0 until weeks) {
            val mon = monday.plusWeeks(col.toLong())
            val first = mon.plusDays(6).withDayOfMonth(1)
            if (!first.isBefore(mon) && !first.isAfter(t)) starts.add(col)
        }
        // The first column gets its month's name when no month starts right after it.
        val cols = ArrayList<Int>()
        if (starts.none { it in 0..2 }) cols.add(0)
        cols.addAll(starts)

        var lastEnd = -Float.MAX_VALUE
        val right = (width - paddingRight).toFloat()
        for (col in cols) {
            val mon = monday.plusWeeks(col.toLong())
            val ym = if (col == 0 && !starts.contains(0)) mon else mon.plusDays(6)
            val name = ym.month.getDisplayName(TextStyle.SHORT, locale)
            val x = gridLeft + col * step
            val w = textPaint.measureText(name)
            if (x < lastEnd + labelSpacing || x + w > right) continue
            textPaint.color = scaleAlpha(labelColor, appearFor(col))
            canvas.drawText(name, x, baseline, textPaint)
            lastEnd = x + w
        }
        textPaint.color = labelColor
    }

    /* ---------------- Touch ---------------- */

    private fun indexAt(x: Float, y: Float): Int {
        ensureLayout()
        if (cell <= 0f) return -1
        val step = cell + gap
        val col = floor((x - gridLeft + gap / 2f) / step).toInt()
        val row = floor((y - gridTop + gap / 2f) / step).toInt()
        if (col !in 0 until weeks || row !in 0 until 7) return -1
        val i = col * 7 + row
        return if (i > todayIndex) -1 else i
    }

    private fun setPressedCell(i: Int) {
        if (pressedIndex == i) return
        pressedIndex = i
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onDayClick == null || !isEnabled || firstMonday == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downIndex = indexAt(event.x, event.y)
                setPressedCell(downIndex)
            }
            MotionEvent.ACTION_MOVE -> {
                val i = indexAt(event.x, event.y)
                setPressedCell(if (i == downIndex) downIndex else -1)
            }
            MotionEvent.ACTION_UP -> {
                val i = indexAt(event.x, event.y)
                setPressedCell(-1)
                if (i >= 0 && i == downIndex) {
                    val monday = firstMonday
                    if (monday != null) {
                        pendingClick = monday.plusDays(i.toLong())
                        performClick()
                    }
                }
                downIndex = -1
            }
            MotionEvent.ACTION_CANCEL -> {
                setPressedCell(-1)
                downIndex = -1
            }
        }
        return true
    }

    /** A tap on a cell, or TalkBack's double tap (which opens today). */
    override fun performClick(): Boolean {
        super.performClick()
        val day = pendingClick ?: today
        pendingClick = null
        if (day != null) onDayClick?.invoke(day)
        return true
    }

    override fun onDetachedFromWindow() {
        mixAnim?.cancel()
        appearAnim?.cancel()
        mix = 1f
        appear = 1f
        super.onDetachedFromWindow()
    }

    private companion object {
        const val DEFAULT_WEEKS = 17
        const val MAX_WEEKS = 60
        val LABEL_ROWS = intArrayOf(0, 2, 4)

        /** Multiplies the color's own alpha by [f]. */
        @ColorInt
        fun scaleAlpha(@ColorInt color: Int, f: Float): Int {
            val a = (Color.alpha(color) * f.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
            return (a shl 24) or (color and 0x00FFFFFF)
        }

        @ColorInt
        fun blend(@ColorInt a: Int, @ColorInt b: Int, t: Float): Int {
            if (t >= 1f || a == b) return b
            if (t <= 0f) return a
            // From fully transparent: keep b's hue and only fade its alpha in.
            val from = if (Color.alpha(a) == 0) (b and 0x00FFFFFF) else a
            val to = if (Color.alpha(b) == 0) (from and 0x00FFFFFF) else b
            fun ch(shift: Int): Int {
                val x = (from shr shift) and 0xFF
                val y = (to shr shift) and 0xFF
                return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
            }
            return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
