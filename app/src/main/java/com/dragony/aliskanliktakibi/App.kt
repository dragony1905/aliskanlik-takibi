package com.dragony.aliskanliktakibi

import android.app.Application
import com.dragony.aliskanliktakibi.data.HabitPrefs
import com.dragony.aliskanliktakibi.notify.HabitNotifier
import com.dragony.aliskanliktakibi.notify.HabitReminders

/** Startup: light/dark mode, the reminder channel, and the reminder alarms. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        HabitPrefs.applyNightMode(this)
        HabitNotifier.createChannels(this)
        HabitReminders.rescheduleAll(this)
    }
}
