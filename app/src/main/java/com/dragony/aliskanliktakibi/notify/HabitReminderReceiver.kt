package com.dragony.aliskanliktakibi.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dragony.aliskanliktakibi.data.HabitStore
import java.time.LocalDate

/** Reminder alarms and the buttons on a reminder (Done / +1, Later). */
class HabitReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        val id = intent.getStringExtra(HabitReminders.EXTRA_ID) ?: return
        val habit = HabitStore.habit(ctx, id)
        if (habit == null) {
            HabitReminders.cancel(ctx, id)
            return
        }
        val today = LocalDate.now()
        when (intent.action) {
            HabitReminders.ACTION_REMIND -> {
                if (habit.remindersOn && HabitReminders.isDue(ctx, habit, today)) {
                    HabitNotifier.showReminder(ctx, habit)
                }
                HabitReminders.update(ctx, id)
            }
            HabitReminders.ACTION_DONE -> {
                // +1 for counted habits, done in full for yes/no habits
                val now = HabitStore.count(ctx, id, today)
                if (now < habit.target) HabitStore.setCount(ctx, id, today, now + 1)
                val after = HabitStore.count(ctx, id, today)
                if (after >= habit.target) HabitNotifier.cancel(ctx, id)
                else HabitNotifier.showReminder(ctx, habit, silent = true)
            }
            HabitReminders.ACTION_SNOOZE -> {
                HabitNotifier.cancel(ctx, id)
                HabitReminders.snooze(ctx, id)
            }
        }
    }
}

/** Puts the alarms back after a restart, an app update or a clock / time zone change. */
class HabitBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        HabitReminders.rescheduleAll(context.applicationContext)
    }
}
