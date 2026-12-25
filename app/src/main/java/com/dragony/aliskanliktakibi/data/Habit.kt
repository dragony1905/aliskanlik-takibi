package com.dragony.aliskanliktakibi.data

import java.time.DayOfWeek
import java.time.LocalDate

/** How often a habit is planned. */
enum class HabitFreq(val id: String) {
    /** Every day. */
    DAILY("daily"),

    /** Only on the weekdays in [Habit.days]. */
    DAYS("days"),

    /** Any days, [Habit.perWeek] times a week (Monday..Sunday). */
    WEEKLY("weekly");

    companion object {
        fun of(id: String?): HabitFreq = values().firstOrNull { it.id == id } ?: DAILY
    }
}

/**
 * One habit. [target] is how many times a day counts as "done" (1 for a plain yes/no habit,
 * 8 for "8 glasses of water"). [unit] is an optional word shown next to the count.
 * [days] is a bit mask of weekdays, bit 0 = Monday ... bit 6 = Sunday.
 * [reminders] are minutes after midnight (0..1439), sorted, at most [Habit.MAX_REMINDERS].
 * [createdDay] is LocalDate.toEpochDay() of the day it was added; days before it are not counted.
 */
data class Habit(
    val id: String,
    val name: String,
    val emoji: String = "✨",
    val color: Int = 0,
    val freq: HabitFreq = HabitFreq.DAILY,
    val days: Int = ALL_DAYS,
    val perWeek: Int = 3,
    val target: Int = 1,
    val unit: String = "",
    val reminders: List<Int> = emptyList(),
    val remindersOn: Boolean = false,
    val note: String = "",
    val createdDay: Long = LocalDate.now().toEpochDay(),
    val archived: Boolean = false,
    val order: Int = 0,
) {
    /** True when the habit is planned on [day] (weekly habits count every day as possible). */
    fun isScheduled(day: LocalDate): Boolean = when (freq) {
        HabitFreq.DAILY, HabitFreq.WEEKLY -> true
        HabitFreq.DAYS -> hasDay(day.dayOfWeek)
    }

    fun hasDay(dow: DayOfWeek): Boolean = (days shr (dow.value - 1)) and 1 == 1

    /** The habit's color from [HabitPalette]. */
    fun colorInt(): Int = HabitPalette.color(color)

    companion object {
        const val ALL_DAYS = 0b1111111
        const val WEEKDAYS = 0b0011111
        const val MAX_REMINDERS = 5
        const val MAX_TARGET = 999
        const val MAX_NAME = 40
        const val MAX_UNIT = 16

        fun dayBit(dow: DayOfWeek): Int = 1 shl (dow.value - 1)
    }
}

/** The colors a habit can have. Index is stored in [Habit.color]. */
object HabitPalette {
    val colors: IntArray = intArrayOf(
        0xFF3B82F6.toInt(), // blue
        0xFF10B981.toInt(), // green
        0xFFF59E0B.toInt(), // amber
        0xFFEF4444.toInt(), // red
        0xFF8B5CF6.toInt(), // violet
        0xFFEC4899.toInt(), // pink
        0xFF06B6D4.toInt(), // cyan
        0xFFF97316.toInt(), // orange
        0xFF84CC16.toInt(), // lime
        0xFF6366F1.toInt(), // indigo
    )

    fun color(index: Int): Int = colors[index.mod(colors.size)]
}

/** Emoji a habit can show in its tile. */
object HabitEmoji {
    val all: List<String> = listOf(
        "💧", "🏃", "📚", "🧘", "💪", "🥗", "😴", "🚶",
        "✍️", "🎯", "🧠", "🪥", "💊", "🍎", "☀️", "🌙",
        "🎸", "🎨", "💻", "🧹", "🌱", "🚴", "🏊", "🙏",
        "📵", "🚭", "☕", "💰", "📞", "❤️", "🐶", "✨",
    )
}

/**
 * Ready-made habits shown on the empty screen and in the editor, so the user can add a common
 * habit in one tap. Names are string resource ids so they follow the app language.
 */
data class HabitTemplate(
    val nameRes: Int,
    val emoji: String,
    val color: Int,
    val target: Int = 1,
    val unitRes: Int = 0,
    val freq: HabitFreq = HabitFreq.DAILY,
    val perWeek: Int = 3,
    val reminder: Int = -1,
)

/** The ready-made habits, in the order they are offered. */
object HabitTemplates {
    val all: List<HabitTemplate> = listOf(
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_water, "💧", 6, target = 8, unitRes = com.dragony.aliskanliktakibi.R.string.habit_tpl_water_unit),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_read, "📚", 7),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_exercise, "💪", 3, freq = HabitFreq.WEEKLY, perWeek = 3),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_meditate, "🧘", 4),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_walk, "🚶", 1),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_wake, "☀️", 2, reminder = 7 * 60),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_teeth, "🪥", 0, target = 2, unitRes = com.dragony.aliskanliktakibi.R.string.habit_tpl_teeth_unit),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_vitamin, "💊", 5, reminder = 9 * 60),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_journal, "✍️", 9, reminder = 22 * 60),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_screen, "📵", 8),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_healthy, "🥗", 1),
        HabitTemplate(com.dragony.aliskanliktakibi.R.string.habit_tpl_sleep, "🌙", 9, reminder = 23 * 60),
    )
}
