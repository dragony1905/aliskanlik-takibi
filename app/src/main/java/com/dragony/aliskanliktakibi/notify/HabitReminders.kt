package com.dragony.aliskanliktakibi.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dragony.aliskanliktakibi.data.Habit
import com.dragony.aliskanliktakibi.data.HabitFreq
import com.dragony.aliskanliktakibi.data.HabitStats
import com.dragony.aliskanliktakibi.data.HabitStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * One alarm per habit, set for its next reminder time. Days the habit isn't planned, or is
 * already done, are skipped. Exact alarms where allowed, otherwise a 10 minute window.
 */
object HabitReminders {

    const val ACTION_REMIND = "com.dragony.aliskanliktakibi.action.REMIND"
    const val ACTION_DONE = "com.dragony.aliskanliktakibi.action.DONE"
    const val ACTION_SNOOZE = "com.dragony.aliskanliktakibi.action.SNOOZE"
    const val EXTRA_ID = "habit_id"
    const val SNOOZE_MINUTES = 30L

    private fun alarms(ctx: Context): AlarmManager? =
        ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private fun intent(ctx: Context, id: String, action: String): Intent =
        Intent(ctx, HabitReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id)

    private fun pending(ctx: Context, id: String, code: Int, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            ctx, code, intent(ctx, id, ACTION_REMIND),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    fun requestCode(id: String): Int = id.hashCode() and 0x3FFFFFFF
    private fun snoozeCode(id: String): Int = requestCode(id) or 0x40000000

    /** Sets (or clears) the habit's alarm after any change. */
    fun update(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val habit = HabitStore.habit(app, id)
        val am = alarms(app) ?: return
        pending(app, id, requestCode(id), PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        if (habit == null || habit.archived || !habit.remindersOn || habit.reminders.isEmpty()) return
        val at = nextTrigger(app, habit, System.currentTimeMillis()) ?: return
        val pi = pending(app, id, requestCode(id), PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        setAlarm(am, at, pi)
    }

    /** Exact when the phone allows it, otherwise within a 10 minute window. */
    private fun setAlarm(am: AlarmManager, at: Long, pi: PendingIntent) {
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, pi)
        } catch (e: SecurityException) {
            am.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, pi)
        }
    }

    fun cancel(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val am = alarms(app) ?: return
        pending(app, id, requestCode(id), PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        pending(app, id, snoozeCode(id), PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        HabitNotifier.cancel(app, id)
    }

    fun rescheduleAll(ctx: Context) {
        HabitStore.habits(ctx, includeArchived = true).forEach { update(ctx, it.id) }
    }

    /** Reminds again in [SNOOZE_MINUTES] minutes. */
    fun snooze(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val am = alarms(app) ?: return
        val pi = pending(app, id, snoozeCode(id), PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val at = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
        setAlarm(am, at, pi)
    }

    /** True when a reminder for [habit] today still makes sense (planned and not done yet). */
    fun isDue(ctx: Context, habit: Habit, day: LocalDate): Boolean {
        if (habit.archived) return false
        val counts = HabitStore.counts(ctx, habit.id)
        if (HabitStats.isDone(habit, counts, day)) return false
        return when (habit.freq) {
            HabitFreq.WEEKLY -> HabitStats.doneInWeek(habit, counts, day) < habit.perWeek
            else -> habit.isScheduled(day)
        }
    }

    /** The next reminder moment after [now] (millis), within the coming 8 days. */
    fun nextTrigger(ctx: Context, habit: Habit, now: Long): Long? {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        for (offset in 0L..8L) {
            val day = today.plusDays(offset)
            if (offset == 0L) {
                if (!isDue(ctx, habit, day)) continue
            } else {
                val ok = when (habit.freq) {
                    HabitFreq.WEEKLY -> {
                        // a new week always needs reminders; the same week only while short
                        val counts = HabitStore.counts(ctx, habit.id)
                        HabitStats.weekStart(day) != HabitStats.weekStart(today) ||
                            HabitStats.doneInWeek(habit, counts, day) < habit.perWeek
                    }
                    else -> habit.isScheduled(day)
                }
                if (!ok) continue
            }
            for (m in habit.reminders) {
                val at = LocalDateTime.of(day, java.time.LocalTime.of(m / 60, m % 60))
                    .atZone(zone).toInstant().toEpochMilli()
                if (at > now + 1_000L) return at
            }
        }
        return null
    }
}
