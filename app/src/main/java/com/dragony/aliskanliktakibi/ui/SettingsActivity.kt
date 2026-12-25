package com.dragony.aliskanliktakibi.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.dragony.aliskanliktakibi.R
import com.dragony.aliskanliktakibi.data.HabitPrefs
import com.dragony.aliskanliktakibi.data.HabitStore
import com.dragony.aliskanliktakibi.notify.HabitNotifier
import kotlin.math.roundToInt

/**
 * Habit's settings, laid out like iOS Settings: grouped Liquid Glass cards for the look
 * (theme mode + accent), notifications, language, backup and restore, data and about.
 */
class SettingsActivity : HabitBaseActivity() {

    private var resetDialog: Dialog? = null
    private var notificationValue: TextView? = null
    private var recreatePending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.habit_activity_settings)

        val content = findViewById<LinearLayout>(R.id.habit_set_content)
        val side = habitDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.habit_set_root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            content.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom + habitDp(28))
            insets
        }

        val back = findViewById<ImageView>(R.id.habit_set_back)
        back.background = HabitGlass.circle(this)
        back.habitPressSpring()
        back.setOnClickListener { finish() }

        listOf(
            R.id.habit_set_card_appearance,
            R.id.habit_set_card_notifications,
            R.id.habit_set_card_language,
            R.id.habit_set_card_data,
            R.id.habit_set_card_about,
        ).forEach { id ->
            findViewById<View>(id).apply {
                background = HabitGlass.card(this@SettingsActivity, CARD_RADIUS)
                clipToOutline = true
            }
        }
        findViewById<View>(R.id.habit_set_appearance_divider).setBackgroundColor(hairlineColor())

        buildThemeTiles()
        buildSwatches()
        buildNotificationRows()
        buildLanguage()
        buildDataRows()
        buildAboutRows()
    }

    override fun onResume() {
        super.onResume()
        notificationValue?.setText(if (HabitNotifier.canPost(this)) R.string.habit_on else R.string.habit_off)
    }

    override fun onDestroy() {
        resetDialog?.setOnDismissListener(null)
        resetDialog?.dismiss()
        resetDialog = null
        super.onDestroy()
    }

    /** Remembers that a recreate is on its way (AppCompat may start one for a light/dark switch). */
    override fun recreate() {
        recreatePending = true
        super.recreate()
    }

    /* ---------------- Appearance: theme mode ---------------- */

    private fun themeLabel(mode: String): Int = when (mode) {
        HabitPrefs.MODE_LIGHT -> R.string.habit_set_theme_light
        HabitPrefs.MODE_DARK -> R.string.habit_set_theme_dark
        HabitPrefs.MODE_BLACK -> R.string.habit_set_theme_black
        HabitPrefs.MODE_WHITE -> R.string.habit_set_theme_white
        else -> R.string.habit_set_theme_system
    }

    private fun buildThemeTiles() {
        val row = findViewById<LinearLayout>(R.id.habit_set_theme_tiles)
        row.removeAllViews()
        val current = HabitPrefs.themeMode(this)
        val accent = habitColor(R.attr.habit_accent, Color.BLUE)
        val accent2 = habitColor(R.attr.habit_accent2, accent)
        val muted = habitColor(R.attr.habit_textMuted, Color.GRAY)
        HabitPrefs.modes.forEach { mode ->
            val selected = mode == current
            val tile = layoutInflater.inflate(R.layout.habit_item_theme_tile, row, false)
            tile.findViewById<View>(R.id.habit_set_tile_ring).background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = habitDpf(17f)
                setColor(Color.TRANSPARENT)
                setStroke(habitDp(2), if (selected) accent else Color.TRANSPARENT)
            }
            tile.findViewById<View>(R.id.habit_set_tile_preview).background =
                ThemePreviewDrawable(mode, accent, accent2, habitDpf(14f), habitDpf(1f))
            val name = getString(themeLabel(mode))
            tile.findViewById<TextView>(R.id.habit_set_tile_label).apply {
                text = name
                setTextColor(if (selected) accent else muted)
                typeface = habitFont(if (selected) R.font.inter_semibold else R.font.inter_medium)
            }
            tile.contentDescription = if (selected) getString(R.string.habit_selected, name) else name
            tile.isSelected = selected
            tile.isClickable = true
            tile.isFocusable = true
            announceAsButton(tile)
            tile.habitPressSpring(0.93f)
            tile.setOnClickListener { pickTheme(mode) }
            row.addView(tile)
        }
    }

    private fun pickTheme(mode: String) {
        if (mode == HabitPrefs.themeMode(this) || recreatePending) return
        val nightBefore = habitIsNight()
        val nightAfter = when (mode) {
            HabitPrefs.MODE_LIGHT, HabitPrefs.MODE_WHITE -> false
            HabitPrefs.MODE_DARK, HabitPrefs.MODE_BLACK -> true
            else -> systemIsNight()
        }
        // Also switches AppCompat's light/dark mode. When that flips, AppCompat recreates the
        // open screens by itself (on Android 9+ through our recreate(), which sets the flag).
        HabitPrefs.setThemeMode(this, mode)
        if (recreatePending) return
        if (nightBefore == nightAfter || Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) recreate()
    }

    private fun systemIsNight(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /* ---------------- Appearance: accent ---------------- */

    private class Swatch(val id: String, @StringRes val label: Int, @ColorInt val c1: Int, @ColorInt val c2: Int)

    private val swatches = listOf(
        Swatch(HabitPrefs.ACCENT_OCEAN, R.string.habit_set_accent_ocean, 0xFF2563EB.toInt(), 0xFF06B6D4.toInt()),
        Swatch(HabitPrefs.ACCENT_TEAL, R.string.habit_set_accent_teal, 0xFF0D9488.toInt(), 0xFF34D399.toInt()),
        Swatch(HabitPrefs.ACCENT_LAVENDER, R.string.habit_set_accent_lavender, 0xFF7C3AED.toInt(), 0xFFEC4899.toInt()),
        Swatch(HabitPrefs.ACCENT_ROSE, R.string.habit_set_accent_rose, 0xFFE11D48.toInt(), 0xFFF472B6.toInt()),
        Swatch(HabitPrefs.ACCENT_SUNSET, R.string.habit_set_accent_sunset, 0xFFEA580C.toInt(), 0xFFF59E0B.toInt()),
    )

    private fun buildSwatches() {
        val row = findViewById<LinearLayout>(R.id.habit_set_swatches)
        row.removeAllViews()
        val current = HabitPrefs.accent(this)
        swatches.firstOrNull { it.id == current }?.let {
            findViewById<TextView>(R.id.habit_set_accent_name).setText(it.label)
        }
        val size = habitDp(44)
        swatches.forEach { s ->
            val selected = s.id == current
            val cell = FrameLayout(this)
            cell.layoutParams = LinearLayout.LayoutParams(0, habitDp(52), 1f)

            val dot = FrameLayout(this)
            dot.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            val fill = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(s.c1, s.c2)).apply {
                shape = GradientDrawable.OVAL
                setStroke(habitDp(1), 0x33FFFFFF)
            }
            dot.background = if (selected) {
                val ring = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(habitDp(2), s.c1)
                }
                LayerDrawable(arrayOf<Drawable>(ring, fill)).apply {
                    val i = habitDp(5)
                    setLayerInset(1, i, i, i, i)
                }
            } else {
                LayerDrawable(arrayOf<Drawable>(fill)).apply {
                    val i = habitDp(3)
                    setLayerInset(0, i, i, i, i)
                }
            }
            if (selected) {
                val tick = ImageView(this)
                tick.layoutParams = FrameLayout.LayoutParams(habitDp(18), habitDp(18), Gravity.CENTER)
                tick.setImageResource(R.drawable.habit_ic_tick)
                tick.imageTintList = ColorStateList.valueOf(Color.WHITE)
                tick.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                dot.addView(tick)
            }
            val name = getString(s.label)
            dot.contentDescription = if (selected) getString(R.string.habit_selected, name) else name
            dot.isSelected = selected
            dot.isClickable = true
            dot.isFocusable = true
            announceAsButton(dot)
            dot.habitPressSpring(0.86f)
            dot.setOnClickListener {
                if (s.id == HabitPrefs.accent(this) || recreatePending) return@setOnClickListener
                HabitPrefs.setAccent(this, s.id)
                recreate()
            }
            cell.addView(dot)
            row.addView(cell)
        }
    }

    /* ---------------- Notifications ---------------- */

    private fun buildNotificationRows() {
        val card = findViewById<LinearLayout>(R.id.habit_set_card_notifications)
        val row = addRow(
            card, R.drawable.habit_ic_bell, R.string.habit_set_notifications, R.string.habit_set_notifications_sub,
        )
        notificationValue = row.findViewById<TextView>(R.id.habit_set_row_value).apply {
            visibility = View.VISIBLE
        }
        showChevron(row)
        makeTappable(row) {
            openFirst(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                Intent(Settings.ACTION_SETTINGS),
            )
        }
    }

    /* ---------------- Language ---------------- */

    private fun buildLanguage() {
        val seg = findViewById<HabitSegmentedControl>(R.id.habit_set_language)
        val langs = HabitPrefs.languages
        seg.setSegments(
            listOf(
                getString(R.string.habit_set_lang_system),
                getString(R.string.habit_set_lang_tr),
                getString(R.string.habit_set_lang_en),
            )
        )
        seg.setSelectedIndex(langs.indexOf(HabitPrefs.language(this)).coerceAtLeast(0))
        seg.setOnSegmentSelectedListener { i ->
            val lang = langs.getOrElse(i) { "" }
            if (lang == HabitPrefs.language(this)) return@setOnSegmentSelectedListener
            // Channel names follow the new language right away.
            HabitNotifier.createChannels(localized(lang))
            // Let the thumb finish its slide before the screens are recreated.
            seg.postDelayed({
                if (!isFinishing && !isDestroyed) HabitPrefs.setLanguage(this, lang)
            }, 260L)
        }
    }

    /** The application context with [lang] ("" = the phone's languages). */
    private fun localized(lang: String): Context {
        val locales = if (lang.isBlank()) Resources.getSystem().configuration.locales
        else LocaleList.forLanguageTags(lang)
        val config = Configuration(applicationContext.resources.configuration)
        config.setLocales(locales)
        return applicationContext.createConfigurationContext(config)
    }

    /* ---------------- Data ---------------- */

    private val exportDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        val ok = try {
            contentResolver.openOutputStream(uri)?.use {
                it.write(HabitStore.exportJson(this).toByteArray(Charsets.UTF_8))
                true
            } ?: false
        } catch (e: Exception) {
            false
        }
        Toast.makeText(this, if (ok) R.string.habit_set_backup_done else R.string.habit_set_backup_failed, Toast.LENGTH_SHORT).show()
    }

    private val importDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val text = try {
            contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
        } catch (e: Exception) {
            null
        }
        if (text == null) {
            Toast.makeText(this, R.string.habit_set_restore_failed, Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        HabitDialogs.confirm(
            this, getString(R.string.habit_set_restore_title), getString(R.string.habit_set_restore_message),
            getString(R.string.habit_set_restore), destructive = false,
        ) {
            val ok = HabitStore.importJson(this, text)
            Toast.makeText(this, if (ok) R.string.habit_set_restore_done else R.string.habit_set_restore_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildDataRows() {
        val card = findViewById<LinearLayout>(R.id.habit_set_card_data)
        val backup = addRow(card, R.drawable.habit_ic_check, R.string.habit_set_backup, R.string.habit_set_backup_sub, GREEN)
        showChevron(backup)
        makeTappable(backup) {
            try {
                exportDoc.launch("aliskanliklar-" + java.time.LocalDate.now() + ".json")
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.habit_set_open_failed, Toast.LENGTH_SHORT).show()
            }
        }
        val restore = addRow(card, R.drawable.habit_ic_reset, R.string.habit_set_restore, R.string.habit_set_restore_sub, BLUE)
        showChevron(restore)
        makeTappable(restore) {
            try {
                importDoc.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.habit_set_open_failed, Toast.LENGTH_SHORT).show()
            }
        }
        val row = addRow(card, R.drawable.habit_ic_trash, R.string.habit_set_reset, 0, RED)
        row.findViewById<TextView>(R.id.habit_set_row_title).setTextColor(RED)
        makeTappable(row) { confirmReset() }
    }

    private fun confirmReset() {
        if (resetDialog?.isShowing == true) return
        resetDialog = HabitDialogs.confirm(
            this, getString(R.string.habit_set_reset_title), getString(R.string.habit_set_reset_message),
            getString(R.string.habit_set_delete),
        ) {
            HabitStore.clearAll(this)
            Toast.makeText(this, R.string.habit_set_reset_done, Toast.LENGTH_SHORT).show()
        }
    }

    /* ---------------- About ---------------- */

    private fun buildAboutRows() {
        val card = findViewById<LinearLayout>(R.id.habit_set_card_about)
        val version = addRow(card, R.drawable.habit_ic_info, R.string.habit_set_version)
        version.findViewById<TextView>(R.id.habit_set_row_value).apply {
            text = appVersion()
            visibility = View.VISIBLE
        }
        val source = addRow(card, R.drawable.habit_ic_code, R.string.habit_set_source, R.string.habit_set_source_sub)
        showChevron(source)
        makeTappable(source) {
            openFirst(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
        }
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }

    /* ---------------- Rows ---------------- */

    private fun hairlineColor(): Int = habitAlpha(habitColor(R.attr.habit_textPrimary, Color.BLACK), 0.10f)

    /** Adds a row (with a hairline above it when it isn't the first) and returns it. */
    private fun addRow(
        card: LinearLayout,
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes subtitle: Int = 0,
        @ColorInt tint: Int = habitColor(R.attr.habit_accent, Color.BLUE),
    ): View {
        if (card.childCount > 0) {
            val line = View(this)
            val h = (resources.displayMetrics.density * 0.6f).roundToInt().coerceAtLeast(1)
            line.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h).apply {
                marginStart = habitDp(58)
            }
            line.setBackgroundColor(hairlineColor())
            line.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            card.addView(line)
        }
        val row = layoutInflater.inflate(R.layout.habit_item_setting_row, card, false)
        // iOS Settings look: a solid colored tile with a white glyph, readable in every theme
        row.findViewById<View>(R.id.habit_set_row_tile).background =
            android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = habitDpf(9f)
                setColor(tint)
            }
        row.findViewById<ImageView>(R.id.habit_set_row_icon).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        row.findViewById<TextView>(R.id.habit_set_row_title).setText(title)
        if (subtitle != 0) {
            row.findViewById<TextView>(R.id.habit_set_row_subtitle).apply {
                setText(subtitle)
                visibility = View.VISIBLE
            }
        }
        card.addView(row)
        return row
    }

    private fun showChevron(row: View) {
        row.findViewById<View>(R.id.habit_set_row_chevron).visibility = View.VISIBLE
    }

    private fun pressedBackground(): Drawable = StateListDrawable().apply {
        setEnterFadeDuration(60)
        setExitFadeDuration(240)
        addState(
            intArrayOf(android.R.attr.state_pressed),
            ColorDrawable(habitColor(R.attr.habit_glassPressed, 0x14000000)),
        )
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }

    /** Whole-row action: pressed highlight, a soft spring and TalkBack reads it as a button. */
    private fun makeTappable(row: View, onTap: () -> Unit) {
        row.background = pressedBackground()
        row.isClickable = true
        row.isFocusable = true
        announceAsButton(row)
        row.habitPressSpring(0.98f)
        row.setOnClickListener { onTap() }
    }

    /** A row with a trailing [HabitSwitch]; tapping anywhere on the row flips it. */
    private fun addSwitchRow(
        card: LinearLayout,
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes subtitle: Int,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ) {
        val row = addRow(card, icon, title, subtitle)
        val sw = row.findViewById<HabitSwitch>(R.id.habit_set_row_switch)
        sw.visibility = View.VISIBLE
        sw.setChecked(checked, false)
        sw.contentDescription = getString(title)
        sw.onCheckedChange = onChange
        row.background = pressedBackground()
        row.habitPressSpring(0.98f)
        row.setOnClickListener { sw.performClick() }
        // TalkBack goes to the texts and the switch itself, not the row.
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun announceAsButton(v: View) {
        ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }

    /** Starts the first intent some app can handle. */
    private fun openFirst(vararg intents: Intent) {
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                // try the next one
            } catch (e: SecurityException) {
                // try the next one
            }
        }
        Toast.makeText(this, R.string.habit_set_open_failed, Toast.LENGTH_SHORT).show()
    }

    /* ---------------- Theme preview tile ---------------- */

    /** A mini phone screen for one theme mode: background, a title line, a card and an accent bar. */
    private class ThemePreviewDrawable(
        private val mode: String,
        @ColorInt private val accent: Int,
        @ColorInt private val accent2: Int,
        private val radius: Float,
        private val unit: Float,
    ) : Drawable() {

        private class Look(val top: Int, val bottom: Int, val card: Int, val line: Int, val border: Int)

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val clip = Path()
        private val half = Path()

        private val light = Look(0xFFF5F7FC.toInt(), 0xFFE2E7F2.toInt(), 0xE6FFFFFF.toInt(), 0x330B0C12, 0x1F000000)
        private val dark = Look(0xFF1A1D29.toInt(), 0xFF05060A.toInt(), 0x2EFFFFFF, 0x59FFFFFF, 0x2EFFFFFF)

        private fun look(): Look = when (mode) {
            HabitPrefs.MODE_LIGHT -> light
            HabitPrefs.MODE_DARK -> dark
            HabitPrefs.MODE_BLACK -> Look(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF1C1C1E.toInt(), 0x59FFFFFF, 0x38FFFFFF)
            HabitPrefs.MODE_WHITE -> Look(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFF2F2F7.toInt(), 0x26000000, 0x24000000)
            else -> Look(0, 0, 0x99FFFFFF.toInt(), 0x66808080, 0x24000000)
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val l = b.left.toFloat()
            val t = b.top.toFloat()
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            val lk = look()

            val save = canvas.save()
            rect.set(l, t, l + w, t + h)
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.clipPath(clip)

            paint.style = Paint.Style.FILL
            if (mode == HabitPrefs.MODE_SYSTEM) {
                // Light in the upper-left half, dark in the lower-right half.
                paint.shader = LinearGradient(l, t, l, t + h, light.top, light.bottom, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, paint)
                paint.shader = LinearGradient(l, t, l, t + h, dark.top, dark.bottom, Shader.TileMode.CLAMP)
                half.reset()
                half.moveTo(l + w, t)
                half.lineTo(l + w, t + h)
                half.lineTo(l, t + h)
                half.close()
                canvas.drawPath(half, paint)
            } else {
                paint.shader = LinearGradient(l, t, l, t + h, lk.top, lk.bottom, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, paint)
            }
            paint.shader = null

            val pad = 7f * unit
            // Title line
            paint.color = lk.line
            rect.set(l + pad, t + 11f * unit, l + pad + w * 0.42f, t + 15f * unit)
            canvas.drawRoundRect(rect, 2f * unit, 2f * unit, paint)
            // Card
            paint.color = lk.card
            rect.set(l + pad - unit, t + h * 0.32f, l + w - pad + unit, t + h * 0.62f)
            canvas.drawRoundRect(rect, 6f * unit, 6f * unit, paint)
            // Accent button
            paint.shader = LinearGradient(l + pad, t, l + w - pad, t, accent, accent2, Shader.TileMode.CLAMP)
            rect.set(l + pad, t + h - pad - 10f * unit, l + w - pad, t + h - pad)
            canvas.drawRoundRect(rect, 5f * unit, 5f * unit, paint)
            paint.shader = null
            canvas.restoreToCount(save)

            // Hairline border so every preview stands out on any background
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = unit
            paint.color = lk.border
            val i = unit / 2f
            rect.set(l + i, t + i, l + w - i, t + h - i)
            canvas.drawRoundRect(rect, radius - i, radius - i, paint)
            paint.style = Paint.Style.FILL
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private companion object {
        const val CARD_RADIUS = 22f
        const val RED = 0xFFFF3B30.toInt()
        const val SOURCE_URL = "https://github.com/dragony1905/aliskanlik-takibi"
        val GREEN = 0xFF34C759.toInt()
        val BLUE = 0xFF007AFF.toInt()
    }
}
