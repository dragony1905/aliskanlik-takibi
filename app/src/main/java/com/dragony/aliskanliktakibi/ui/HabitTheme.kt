package com.dragony.aliskanliktakibi.ui

import android.app.Activity
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.dragony.aliskanliktakibi.data.HabitPrefs
import com.dragony.aliskanliktakibi.R

/** Maps the shared [HabitPrefs] choices (look and accent) to Habit's theme overlays. */
internal object HabitTheme {

    private fun accentOverlay(id: String): Int = when (id) {
        "teal" -> R.style.ThemeOverlay_Habit_Teal
        "lavender" -> R.style.ThemeOverlay_Habit_Lavender
        "rose" -> R.style.ThemeOverlay_Habit_Rose
        "sunset" -> R.style.ThemeOverlay_Habit_Sunset
        else -> R.style.ThemeOverlay_Habit_Ocean
    }

    /** Call before super.onCreate so the views are inflated with the right colors. */
    fun apply(activity: Activity) {
        val theme = activity.theme
        theme.applyStyle(accentOverlay(HabitPrefs.accent(activity)), true)
        when (HabitPrefs.themeMode(activity)) {
            "black" -> theme.applyStyle(R.style.ThemeOverlay_Habit_Black, true)
            "white" -> theme.applyStyle(R.style.ThemeOverlay_Habit_White, true)
        }
    }
}

/**
 * Base for Habit's screens: applies the accent / plain overlays, draws edge-to-edge, and
 * recreates itself when the look was changed in Settings.
 */
abstract class HabitBaseActivity : AppCompatActivity() {

    private var themeStamp: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        HabitTheme.apply(this)
        themeStamp = HabitPrefs.stamp(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            val light = !habitIsNight()
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    override fun onResume() {
        super.onResume()
        val now = HabitPrefs.stamp(this)
        if (themeStamp != null && themeStamp != now) {
            themeStamp = now
            recreate()
        }
    }
}
