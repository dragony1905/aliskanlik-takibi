package com.dragony.aliskanliktakibi.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.min
import kotlin.math.roundToInt

/** Numbers shown for one habit. */
data class HabitSummary(
    /** Current streak, in days (daily / chosen days) or in weeks (weekly habits). */
    val currentStreak: Int,
    val bestStreak: Int,
    /** True when the streaks count weeks. */
    val streakInWeeks: Boolean,
    /** Percent of planned days done in the last 30 days, 0..100. */
    val rate30: Int,
    /** Days the habit was done (count reached the target). */
    val doneDays: Int,
    /** Sum of all counts (e.g. glasses of water drunk). */
    val totalCount: Int,
)

/**
 * Streaks and rates, worked out from a habit and its counts (epoch day -> count).
 * Weeks run Monday to Sunday. A planned day that hasn't been done yet today never breaks a streak.
 */
object HabitStats {

    fun weekStart(day: LocalDate): LocalDate =
        day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun isDone(h: Habit, counts: Map<Long, Int>, day: LocalDate): Boolean =
        (counts[day.toEpochDay()] ?: 0) >= h.target

    /** 0..1: how much of [day]'s target is reached. */
    fun dayProgress(h: Habit, counts: Map<Long, Int>, day: LocalDate): Float {
        val c = counts[day.toEpochDay()] ?: 0
        return (c.toFloat() / h.target).coerceIn(0f, 1f)
    }

    /** Days done in the Monday..Sunday week that holds [day]. */
    fun doneInWeek(h: Habit, counts: Map<Long, Int>, day: LocalDate): Int {
        val start = weekStart(day)
        return (0L until 7L).count { isDone(h, counts, start.plusDays(it)) }
    }

    /** The first day that counts: the day it was added, or an earlier day the user filled in. */
    fun firstDay(h: Habit, counts: Map<Long, Int>): LocalDate {
        val firstRecord = counts.filterValues { it > 0 }.keys.minOrNull()
        val first = if (firstRecord != null) min(firstRecord, h.createdDay) else h.createdDay
        return LocalDate.ofEpochDay(first)
    }

    fun summary(h: Habit, counts: Map<Long, Int>, today: LocalDate = LocalDate.now()): HabitSummary {
        val first = firstDay(h, counts)
        val doneDays = counts.count { it.value >= h.target }
        val total = counts.values.sum()
        return if (h.freq == HabitFreq.WEEKLY) {
            HabitSummary(
                currentStreak = currentWeekStreak(h, counts, first, today),
                bestStreak = bestWeekStreak(h, counts, first, today),
                streakInWeeks = true,
                rate30 = rate30(h, counts, first, today),
                doneDays = doneDays,
                totalCount = total,
            )
        } else {
            HabitSummary(
                currentStreak = currentDayStreak(h, counts, first, today),
                bestStreak = bestDayStreak(h, counts, first, today),
                streakInWeeks = false,
                rate30 = rate30(h, counts, first, today),
                doneDays = doneDays,
                totalCount = total,
            )
        }
    }

    /** Just the current streak (for list rows). */
    fun currentStreak(h: Habit, counts: Map<Long, Int>, today: LocalDate = LocalDate.now()): Int {
        val first = firstDay(h, counts)
        return if (h.freq == HabitFreq.WEEKLY) currentWeekStreak(h, counts, first, today)
        else currentDayStreak(h, counts, first, today)
    }

    private fun currentDayStreak(h: Habit, counts: Map<Long, Int>, first: LocalDate, today: LocalDate): Int {
        var day = today
        if (!isDone(h, counts, today)) day = today.minusDays(1)
        var streak = 0
        var guard = 0
        while (!day.isBefore(first) && guard < 4000) {
            guard++
            if (h.isScheduled(day)) {
                if (isDone(h, counts, day)) streak++ else break
            } else if (isDone(h, counts, day)) {
                // an extra day done on a rest day still counts
                streak++
            }
            day = day.minusDays(1)
        }
        return streak
    }

    private fun bestDayStreak(h: Habit, counts: Map<Long, Int>, first: LocalDate, today: LocalDate): Int {
        var best = 0
        var run = 0
        var day = first
        var guard = 0
        while (!day.isAfter(today) && guard < 4000) {
            guard++
            val done = isDone(h, counts, day)
            if (done) {
                run++
                if (run > best) best = run
            } else if (h.isScheduled(day) && day != today) {
                run = 0
            }
            day = day.plusDays(1)
        }
        return best
    }

    private fun weekMet(h: Habit, counts: Map<Long, Int>, weekStart: LocalDate): Boolean =
        doneInWeek(h, counts, weekStart) >= h.perWeek

    private fun currentWeekStreak(h: Habit, counts: Map<Long, Int>, first: LocalDate, today: LocalDate): Int {
        var week = weekStart(today)
        if (!weekMet(h, counts, week)) week = week.minusWeeks(1)
        val firstWeek = weekStart(first)
        var streak = 0
        var guard = 0
        while (!week.isBefore(firstWeek) && guard < 600) {
            guard++
            if (weekMet(h, counts, week)) streak++ else break
            week = week.minusWeeks(1)
        }
        return streak
    }

    private fun bestWeekStreak(h: Habit, counts: Map<Long, Int>, first: LocalDate, today: LocalDate): Int {
        var best = 0
        var run = 0
        var week = weekStart(first)
        val thisWeek = weekStart(today)
        var guard = 0
        while (!week.isAfter(thisWeek) && guard < 600) {
            guard++
            if (weekMet(h, counts, week)) {
                run++
                if (run > best) best = run
            } else if (week != thisWeek) {
                run = 0
            }
            week = week.plusWeeks(1)
        }
        return best
    }

    /** Percent done of what was planned in the last 30 days (since the habit started). */
    private fun rate30(h: Habit, counts: Map<Long, Int>, first: LocalDate, today: LocalDate): Int {
        val from = maxOf(first, today.minusDays(29))
        if (from.isAfter(today)) return 0
        var planned = 0
        var done = 0
        var day = from
        while (!day.isAfter(today)) {
            val isDone = isDone(h, counts, day)
            if (h.freq != HabitFreq.WEEKLY && h.isScheduled(day)) {
                // today only counts once it is done
                if (day != today || isDone) planned++
            }
            if (isDone) done++
            day = day.plusDays(1)
        }
        if (h.freq == HabitFreq.WEEKLY) {
            val days = (today.toEpochDay() - from.toEpochDay() + 1).toInt()
            val expected = (h.perWeek * days / 7f).coerceAtLeast(1f)
            return (min(done.toFloat(), expected) / expected * 100f).roundToInt().coerceIn(0, 100)
        }
        if (planned == 0) return if (done > 0) 100 else 0
        return (min(done, planned).toFloat() / planned * 100f).roundToInt().coerceIn(0, 100)
    }

    /**
     * 0..1 for the whole day across [habits] (the "all habits" heat map): planned habits that were
     * done, out of the planned ones. Weekly habits only count on days they were done.
     * Returns -1 when nothing was planned that day.
     */
    fun overallDay(habits: List<Habit>, counts: Map<String, Map<Long, Int>>, day: LocalDate): Float {
        var planned = 0f
        var done = 0f
        val key = day.toEpochDay()
        habits.forEach { h ->
            val c = counts[h.id] ?: emptyMap()
            if (key < firstDay(h, c).toEpochDay()) return@forEach
            val p = dayProgress(h, c, day)
            if (h.freq == HabitFreq.WEEKLY) {
                if (p >= 1f) { planned += 1f; done += 1f }
            } else if (h.isScheduled(day)) {
                planned += 1f
                done += p
            } else if (p >= 1f) {
                planned += 1f
                done += 1f
            }
        }
        return if (planned == 0f) -1f else done / planned
    }
}
