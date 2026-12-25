package com.dragony.aliskanliktakibi.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.Habit
import com.dragony.aliskanliktakibi.data.HabitPrefs
import com.dragony.aliskanliktakibi.data.HabitStats
import com.dragony.aliskanliktakibi.data.HabitStore
import com.dragony.aliskanliktakibi.ui.MainActivity
import java.time.LocalDate

/** The reminder notification: habit name, today's progress and streak, Done (+1) and Later buttons. */
object HabitNotifier {

    const val CHANNEL_REMINDERS = "habit_reminders"

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val l = HabitPrefs.localized(ctx)
        val ch = NotificationChannel(
            CHANNEL_REMINDERS,
            l.getString(R.string.habit_channel_reminders),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = l.getString(R.string.habit_channel_reminders_desc) }
        nm.createNotificationChannel(ch)
    }

    /** True when notifications can be shown (permission given and not switched off). */
    fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    /** Android 13+ needs a runtime permission before the first reminder. */
    fun needsPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    private fun notifId(id: String): Int = HabitReminders.requestCode(id)

    fun cancel(ctx: Context, id: String) {
        NotificationManagerCompat.from(ctx).cancel(notifId(id))
    }

    fun showReminder(ctx: Context, habit: Habit, silent: Boolean = false) {
        if (!canPost(ctx)) return
        createChannels(ctx)
        val l = HabitPrefs.localized(ctx)
        val today = LocalDate.now()
        val counts = HabitStore.counts(ctx, habit.id)
        val count = counts[today.toEpochDay()] ?: 0
        val streak = HabitStats.currentStreak(habit, counts, today)

        val parts = mutableListOf<String>()
        if (habit.target > 1) {
            val unit = if (habit.unit.isBlank()) "" else " " + habit.unit
            parts.add(l.getString(R.string.habit_notif_progress, count, habit.target, unit))
        } else {
            parts.add(l.getString(R.string.habit_notif_not_yet))
        }
        if (streak > 0) {
            parts.add(
                if (habit.freq == com.dragony.aliskanliktakibi.data.HabitFreq.WEEKLY)
                    l.resources.getQuantityString(R.plurals.habit_streak_weeks, streak, streak)
                else l.resources.getQuantityString(R.plurals.habit_streak_days, streak, streak)
            )
        }

        val open = PendingIntent.getActivity(
            ctx, notifId(habit.id),
            Intent(ctx, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(action: String, offset: Int): PendingIntent = PendingIntent.getBroadcast(
            ctx, notifId(habit.id) xor offset,
            Intent(ctx, HabitReminderReceiver::class.java)
                .setAction(action)
                .putExtra(HabitReminders.EXTRA_ID, habit.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val n = NotificationCompat.Builder(ctx, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.habit_ic_stat_check)
            .setColor(habit.colorInt())
            .setContentTitle("${habit.emoji}  ${habit.name}")
            .setContentText(parts.joinToString(" · "))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(silent)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(
                0,
                l.getString(if (habit.target > 1) R.string.habit_notif_plus_one else R.string.habit_notif_done),
                action(HabitReminders.ACTION_DONE, 0x1000),
            )
            .addAction(0, l.getString(R.string.habit_notif_later), action(HabitReminders.ACTION_SNOOZE, 0x2000))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(notifId(habit.id), n)
        } catch (e: SecurityException) {
            // permission was taken away
        }
    }
}
