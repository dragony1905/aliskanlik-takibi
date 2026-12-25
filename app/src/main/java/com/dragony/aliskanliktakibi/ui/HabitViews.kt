package com.dragony.aliskanliktakibi.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.annotation.ColorInt
import com.dragony.aliskanliktakibi.R
import kotlin.math.max
import kotlin.math.min

/**
 * The round check button on a habit row. Empty ring when not started, a progress arc with the
 * count inside for counted habits, and a filled circle with a white check when done.
 */
class HabitCheckButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    @ColorInt
    var color: Int = context.habitColor(R.attr.habit_accent, Color.BLUE)
        set(v) { field = v; invalidate() }

    private var count = 0
    private var target = 1
    private var shown = 0f
    private var pop = 1f
    private var anim: ValueAnimator? = null
    private var popAnim: ValueAnimator? = null

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val check = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = context.habitFont(R.font.inter_bold)
    }
    private val oval = RectF()
    private val path = Path()

    /** Shows [count] of [target]; animates from the old state when [animate]. */
    fun setProgress(count: Int, target: Int, animate: Boolean) {
        val before = this.count >= this.target
        this.count = count
        this.target = max(1, target)
        val to = (count.toFloat() / this.target).coerceIn(0f, 1f)
        anim?.cancel()
        if (animate && isAttachedToWindow) {
            anim = ValueAnimator.ofFloat(shown, to).apply {
                duration = 380L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
            val after = count >= this.target
            if (after && !before) {
                popAnim?.cancel()
                popAnim = ValueAnimator.ofFloat(0.82f, 1f).apply {
                    duration = 420L
                    interpolator = OvershootInterpolator(3f)
                    addUpdateListener { pop = it.animatedValue as Float; invalidate() }
                    start()
                }
            }
        } else {
            shown = to
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = context.habitDp(46)
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val stroke = size * 0.085f
        val r = size / 2f - stroke
        val done = count >= target

        canvas.save()
        canvas.scale(pop, pop, cx, cy)
        if (done && shown >= 0.999f) {
            fill.color = color
            canvas.drawCircle(cx, cy, r + stroke / 2f, fill)
            check.strokeWidth = size * 0.09f
            path.reset()
            path.moveTo(cx - r * 0.42f, cy + r * 0.02f)
            path.lineTo(cx - r * 0.1f, cy + r * 0.34f)
            path.lineTo(cx + r * 0.46f, cy - r * 0.3f)
            canvas.drawPath(path, check)
        } else {
            track.strokeWidth = stroke
            track.color = habitAlpha(color, if (context.habitIsNight()) 0.42f else 0.28f)
            canvas.drawCircle(cx, cy, r, track)
            if (shown > 0f) {
                arc.strokeWidth = stroke
                arc.color = color
                oval.set(cx - r, cy - r, cx + r, cy + r)
                canvas.drawArc(oval, -90f, 360f * shown, false, arc)
            }
            if (target > 1) {
                text.color = context.habitColor(R.attr.habit_textPrimary, Color.BLACK)
                text.textSize = if (count >= 100) size * 0.24f else size * 0.3f
                canvas.drawText(count.toString(), cx, cy - (text.descent() + text.ascent()) / 2f, text)
            }
        }
        canvas.restore()
    }

    override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name

    override fun onDetachedFromWindow() {
        anim?.cancel()
        popAnim?.cancel()
        shown = (count.toFloat() / target).coerceIn(0f, 1f)
        pop = 1f
        super.onDetachedFromWindow()
    }
}

/** A small ring with text in the middle (day cells and the today summary). */
class HabitMiniRing @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var progress: Float = 0f
        private set
    var centerText: String = ""
        set(v) { field = v; invalidate() }
    var textSizeFactor = 0.34f
    var strokeFactor = 0.1f
    var bold = true
    var textColor: Int = context.habitColor(R.attr.habit_textPrimary, Color.BLACK)
        set(v) { field = v; invalidate() }

    private var anim: ValueAnimator? = null
    private val a1 = context.habitColor(R.attr.habit_accent, Color.BLUE)
    private val a2 = context.habitColor(R.attr.habit_accent2, a1)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = context.habitColor(R.attr.habit_trackFill, 0x14000000)
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val oval = RectF()

    fun setProgress(p: Float, animate: Boolean) {
        val to = p.coerceIn(0f, 1f)
        anim?.cancel()
        if (animate && isAttachedToWindow) {
            anim = ValueAnimator.ofFloat(progress, to).apply {
                duration = 600L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { progress = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            progress = to
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val stroke = size * strokeFactor
        val r = size / 2f - stroke / 2f - 1f
        track.strokeWidth = stroke
        canvas.drawCircle(cx, cy, r, track)
        if (progress > 0f) {
            arc.strokeWidth = stroke
            arc.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, a1, a2, Shader.TileMode.CLAMP)
            oval.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(oval, -90f, 360f * progress, false, arc)
        }
        if (centerText.isNotEmpty()) {
            text.typeface = context.habitFont(if (bold) R.font.inter_bold else R.font.inter_semibold)
            text.textSize = size * textSizeFactor
            text.color = textColor
            canvas.drawText(centerText, cx, cy - (text.descent() + text.ascent()) / 2f, text)
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }
}

/** Seven rounded bars (0..1 each) with weekday labels; the last bar is today. */
class HabitBarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var values = FloatArray(0)
    private var labels: List<String> = emptyList()
    private var grow = 1f
    private var anim: ValueAnimator? = null
    private val a1 = context.habitColor(R.attr.habit_accent, Color.BLUE)
    private val a2 = context.habitColor(R.attr.habit_accent2, a1)
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.habitColor(R.attr.habit_trackFill, 0x14000000)
    }
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = context.habitDpf(12f)
        typeface = context.habitFont(R.font.inter_medium)
        color = context.habitColor(R.attr.habit_textMuted, Color.GRAY)
    }
    private val value = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = context.habitDpf(11f)
        typeface = context.habitFont(R.font.inter_semibold)
        color = context.habitColor(R.attr.habit_textPrimary, Color.BLACK)
    }
    private val rect = RectF()

    fun setData(v: FloatArray, l: List<String>, animate: Boolean) {
        values = v
        labels = l
        anim?.cancel()
        if (animate && isAttachedToWindow) {
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 700L
                interpolator = DecelerateInterpolator(1.8f)
                addUpdateListener { grow = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            grow = 1f
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.habitDp(140))
    }

    override fun onDraw(canvas: Canvas) {
        val n = values.size
        if (n == 0) return
        val labelH = context.habitDpf(22f)
        val topPad = context.habitDpf(18f)
        val chartH = height - labelH - topPad
        val slot = width.toFloat() / n
        val bw = min(slot * 0.5f, context.habitDpf(26f))
        val rad = bw / 2.6f
        for (i in 0 until n) {
            val cx = slot * i + slot / 2f
            rect.set(cx - bw / 2f, topPad, cx + bw / 2f, topPad + chartH)
            canvas.drawRoundRect(rect, rad, rad, empty)
            val v = values[i].coerceIn(0f, 1f) * grow
            if (v > 0f) {
                val h = max(bw, chartH * v)
                rect.set(cx - bw / 2f, topPad + chartH - h, cx + bw / 2f, topPad + chartH)
                val today = i == n - 1
                bar.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
                    if (today) a1 else habitAlpha(a1, 0.55f), if (today) a2 else habitAlpha(a2, 0.55f),
                    Shader.TileMode.CLAMP)
                canvas.drawRoundRect(rect, rad, rad, bar)
            }
            if (values[i] > 0f) {
                val pct = (values[i] * 100).toInt().toString() + "%"
                canvas.drawText(pct, cx, topPad + chartH - max(bw, chartH * v) - context.habitDpf(5f), value)
            }
            labels.getOrNull(i)?.let { canvas.drawText(it, cx, height - context.habitDpf(4f), label) }
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        grow = 1f
        super.onDetachedFromWindow()
    }
}

/** Lays children out left to right and wraps to a new line when the row is full. */
class HabitFlowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    var gap: Int = context.habitDp(8)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            c.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + c.measuredWidth > maxW) {
                x = 0
                y += rowH + gap
                rowH = 0
            }
            x += c.measuredWidth + gap
            rowH = max(rowH, c.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            if (x > 0 && x + c.measuredWidth > maxW) {
                x = 0
                y += rowH + gap
                rowH = 0
            }
            c.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + c.measuredWidth, paddingTop + y + c.measuredHeight)
            x += c.measuredWidth + gap
            rowH = max(rowH, c.measuredHeight)
        }
    }
}
