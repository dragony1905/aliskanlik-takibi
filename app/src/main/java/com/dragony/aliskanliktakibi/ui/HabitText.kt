package com.dragony.aliskanliktakibi.ui

import android.content.Context
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.Habit
import com.dragony.aliskanliktakibi.data.HabitFreq
import java.time.DayOfWeek

/** Short texts about a habit that several screens show. */
object HabitText {

    /** "Every day", "Weekdays", "Mo, We, Fr" or "3× a week". */
    fun frequency(ctx: Context, h: Habit): String = when (h.freq) {
        HabitFreq.DAILY -> ctx.getString(R.string.habit_every_day)
        HabitFreq.WEEKLY -> ctx.getString(R.string.habit_times_week, h.perWeek)
        HabitFreq.DAYS -> when (h.days and Habit.ALL_DAYS) {
            Habit.ALL_DAYS -> ctx.getString(R.string.habit_every_day)
            Habit.WEEKDAYS -> ctx.getString(R.string.habit_weekdays)
            0b1100000 -> ctx.getString(R.string.habit_weekends)
            else -> {
                val names = ctx.resources.getStringArray(R.array.habit_weekday_short)
                DayOfWeek.values().filter { h.hasDay(it) }.joinToString(", ") { names[it.value - 1] }
            }
        }
    }

    /** "3/8 glasses" for counted habits, "" for yes/no habits. */
    fun count(ctx: Context, h: Habit, count: Int): String {
        if (h.target <= 1) return ""
        val unit = if (h.unit.isBlank()) "" else " " + h.unit
        return ctx.getString(R.string.habit_count_progress, count, h.target, unit)
    }

    /** "5 day streak" / "2 week streak". */
    fun streak(ctx: Context, h: Habit, streak: Int): String =
        if (h.freq == HabitFreq.WEEKLY) ctx.resources.getQuantityString(R.plurals.habit_streak_weeks, streak, streak)
        else ctx.resources.getQuantityString(R.plurals.habit_streak_days, streak, streak)

    /** Minutes after midnight as "07:30". */
    fun time(minutes: Int): String = String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

    /** Short weekday names, Monday first (Pt, Sa, ...). */
    fun weekdayShort(ctx: Context): Array<String> = ctx.resources.getStringArray(R.array.habit_weekday_short)
}
