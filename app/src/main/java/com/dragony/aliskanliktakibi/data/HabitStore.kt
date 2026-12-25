package com.dragony.aliskanliktakibi.data

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import com.dragony.aliskanliktakibi.notify.HabitReminders
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/**
 * All habits and their daily counts, kept in one JSON file on the phone (filesDir/habit_data.json).
 * Everything is cached in memory after the first read; every change is written straight away and
 * the open screens are told through [Listener]. Reminder alarms follow every change.
 */
object HabitStore {

    fun interface Listener {
        fun onHabitsChanged()
    }

    private const val FILE = "habit_data.json"
    private const val PREFS = "habit_prefs"
    private const val VERSION = 1

    private var loaded = false
    private val habits = mutableListOf<Habit>()

    /** habit id -> (epoch day -> count) */
    private val counts = mutableMapOf<String, MutableMap<Long, Int>>()
    private val listeners = mutableSetOf<Listener>()

    fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun addListener(l: Listener) = synchronized(this) { listeners.add(l) }
    fun removeListener(l: Listener) = synchronized(this) { listeners.remove(l) }

    fun newId(): String = UUID.randomUUID().toString().substring(0, 12)

    /* ---------------- Reading ---------------- */

    /** Habits in their list order. Archived ones only when [includeArchived]. */
    fun habits(ctx: Context, includeArchived: Boolean = false): List<Habit> = synchronized(this) {
        ensure(ctx)
        habits.filter { includeArchived || !it.archived }.sortedBy { it.order }
    }

    fun archived(ctx: Context): List<Habit> = synchronized(this) {
        ensure(ctx)
        habits.filter { it.archived }.sortedBy { it.order }
    }

    fun habit(ctx: Context, id: String?): Habit? = synchronized(this) {
        if (id == null) return null
        ensure(ctx)
        habits.firstOrNull { it.id == id }
    }

    fun count(ctx: Context, id: String, day: LocalDate): Int = synchronized(this) {
        ensure(ctx)
        counts[id]?.get(day.toEpochDay()) ?: 0
    }

    /** A copy of all counts of one habit (epoch day -> count, only days above 0). */
    fun counts(ctx: Context, id: String): Map<Long, Int> = synchronized(this) {
        ensure(ctx)
        HashMap(counts[id] ?: emptyMap())
    }

    fun isDone(ctx: Context, habit: Habit, day: LocalDate): Boolean =
        count(ctx, habit.id, day) >= habit.target

    /* ---------------- Changing ---------------- */

    /** Adds a new habit (at the end of the list) or replaces the one with the same id. */
    fun save(ctx: Context, habit: Habit) {
        synchronized(this) {
            ensure(ctx)
            val i = habits.indexOfFirst { it.id == habit.id }
            val clean = habit.copy(
                name = habit.name.trim().take(Habit.MAX_NAME),
                unit = habit.unit.trim().take(Habit.MAX_UNIT),
                target = habit.target.coerceIn(1, Habit.MAX_TARGET),
                perWeek = habit.perWeek.coerceIn(1, 7),
                days = (habit.days and Habit.ALL_DAYS).let { if (it == 0) Habit.ALL_DAYS else it },
                reminders = habit.reminders.filter { it in 0..1439 }.distinct().sorted()
                    .take(Habit.MAX_REMINDERS),
            )
            if (i >= 0) {
                habits[i] = clean
            } else {
                val order = (habits.maxOfOrNull { it.order } ?: -1) + 1
                habits.add(clean.copy(order = order))
            }
            write(ctx)
        }
        HabitReminders.update(ctx, habit.id)
        notifyChanged()
    }

    fun delete(ctx: Context, id: String) {
        synchronized(this) {
            ensure(ctx)
            habits.removeAll { it.id == id }
            counts.remove(id)
            write(ctx)
        }
        HabitReminders.cancel(ctx, id)
        notifyChanged()
    }

    fun setArchived(ctx: Context, id: String, archived: Boolean) {
        val h = habit(ctx, id) ?: return
        save(ctx, h.copy(archived = archived))
    }

    /** Moves a habit to [toIndex] among the active habits. */
    fun move(ctx: Context, id: String, toIndex: Int) {
        synchronized(this) {
            ensure(ctx)
            val active = habits.filter { !it.archived }.sortedBy { it.order }.toMutableList()
            val from = active.indexOfFirst { it.id == id }
            if (from < 0) return
            val item = active.removeAt(from)
            active.add(toIndex.coerceIn(0, active.size), item)
            active.forEachIndexed { index, h ->
                val i = habits.indexOfFirst { it.id == h.id }
                if (i >= 0) habits[i] = h.copy(order = index)
            }
            write(ctx)
        }
        notifyChanged()
    }

    /** Sets the count of [day] (0 removes it). */
    fun setCount(ctx: Context, id: String, day: LocalDate, value: Int) {
        synchronized(this) {
            ensure(ctx)
            if (habits.none { it.id == id }) return
            val map = counts.getOrPut(id) { mutableMapOf() }
            val v = value.coerceIn(0, Habit.MAX_TARGET * 10)
            if (v == 0) map.remove(day.toEpochDay()) else map[day.toEpochDay()] = v
            write(ctx)
        }
        HabitReminders.update(ctx, id)
        notifyChanged()
    }

    /**
     * The one-tap action: adds one to [day]'s count, and when the habit is already done for
     * that day it goes back to 0 (so a second tap on a done yes/no habit undoes it).
     * Returns the new count.
     */
    fun tap(ctx: Context, habit: Habit, day: LocalDate): Int {
        val now = count(ctx, habit.id, day)
        val next = if (now >= habit.target) 0 else now + 1
        setCount(ctx, habit.id, day, next)
        return next
    }

    /** Marks [day] done in full (count = target). */
    fun complete(ctx: Context, habit: Habit, day: LocalDate) {
        if (count(ctx, habit.id, day) < habit.target) setCount(ctx, habit.id, day, habit.target)
    }

    /** Deletes every habit and record (settings: "Delete all data"). */
    fun clearAll(ctx: Context) {
        val ids = synchronized(this) {
            ensure(ctx)
            val ids = habits.map { it.id }
            habits.clear()
            counts.clear()
            write(ctx)
            ids
        }
        ids.forEach { HabitReminders.cancel(ctx, it) }
        notifyChanged()
    }

    /* ---------------- Backup ---------------- */

    fun exportJson(ctx: Context): String = synchronized(this) {
        ensure(ctx)
        toJson().toString(2)
    }

    /** Replaces everything with a backup made by [exportJson]. Returns false if it can't be read. */
    fun importJson(ctx: Context, text: String): Boolean {
        val oldIds: List<String>
        synchronized(this) {
            ensure(ctx)
            val parsedHabits = mutableListOf<Habit>()
            val parsedCounts = mutableMapOf<String, MutableMap<Long, Int>>()
            try {
                parse(JSONObject(text), parsedHabits, parsedCounts)
            } catch (e: Exception) {
                return false
            }
            oldIds = habits.map { it.id }
            habits.clear()
            habits.addAll(parsedHabits)
            counts.clear()
            counts.putAll(parsedCounts)
            write(ctx)
        }
        oldIds.forEach { HabitReminders.cancel(ctx, it) }
        HabitReminders.rescheduleAll(ctx)
        notifyChanged()
        return true
    }

    /* ---------------- File ---------------- */

    private fun file(ctx: Context) = AtomicFile(File(ctx.applicationContext.filesDir, FILE))

    private fun ensure(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = file(ctx)
            if (!f.baseFile.exists()) return
            val text = String(f.readFully(), Charsets.UTF_8)
            parse(JSONObject(text), habits, counts)
        } catch (e: Exception) {
            habits.clear()
            counts.clear()
        }
    }

    private fun write(ctx: Context) {
        val f = file(ctx)
        val out = try {
            f.startWrite()
        } catch (e: Exception) {
            return
        }
        try {
            out.write(toJson().toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
        }
    }

    private fun notifyChanged() {
        val copy = synchronized(this) { listeners.toList() }
        copy.forEach { it.onHabitsChanged() }
    }

    private fun toJson(): JSONObject {
        val arr = JSONArray()
        habits.forEach { h ->
            val c = JSONObject()
            counts[h.id]?.toSortedMap()?.forEach { (day, n) -> c.put(day.toString(), n) }
            arr.put(
                JSONObject()
                    .put("id", h.id)
                    .put("name", h.name)
                    .put("emoji", h.emoji)
                    .put("color", h.color)
                    .put("freq", h.freq.id)
                    .put("days", h.days)
                    .put("perWeek", h.perWeek)
                    .put("target", h.target)
                    .put("unit", h.unit)
                    .put("reminders", JSONArray(h.reminders))
                    .put("remindersOn", h.remindersOn)
                    .put("note", h.note)
                    .put("created", h.createdDay)
                    .put("archived", h.archived)
                    .put("order", h.order)
                    .put("counts", c)
            )
        }
        return JSONObject().put("app", "aliskanlik-takibi").put("version", VERSION).put("habits", arr)
    }

    private fun parse(
        root: JSONObject,
        outHabits: MutableList<Habit>,
        outCounts: MutableMap<String, MutableMap<Long, Int>>,
    ) {
        val arr = root.getJSONArray("habits")
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optString("id").ifBlank { newId() }
            val rem = o.optJSONArray("reminders")
            val reminders = mutableListOf<Int>()
            if (rem != null) for (j in 0 until rem.length()) reminders.add(rem.optInt(j, -1))
            outHabits.add(
                Habit(
                    id = id,
                    name = o.optString("name").take(Habit.MAX_NAME),
                    emoji = o.optString("emoji", "✨").ifBlank { "✨" },
                    color = o.optInt("color", 0),
                    freq = HabitFreq.of(o.optString("freq")),
                    days = o.optInt("days", Habit.ALL_DAYS).let { if (it and Habit.ALL_DAYS == 0) Habit.ALL_DAYS else it and Habit.ALL_DAYS },
                    perWeek = o.optInt("perWeek", 3).coerceIn(1, 7),
                    target = o.optInt("target", 1).coerceIn(1, Habit.MAX_TARGET),
                    unit = o.optString("unit").take(Habit.MAX_UNIT),
                    reminders = reminders.filter { it in 0..1439 }.distinct().sorted().take(Habit.MAX_REMINDERS),
                    remindersOn = o.optBoolean("remindersOn", false),
                    note = o.optString("note"),
                    createdDay = o.optLong("created", LocalDate.now().toEpochDay()),
                    archived = o.optBoolean("archived", false),
                    order = o.optInt("order", i),
                )
            )
            val c = o.optJSONObject("counts")
            if (c != null) {
                val map = mutableMapOf<Long, Int>()
                c.keys().forEach { k ->
                    val day = k.toLongOrNull()
                    val n = c.optInt(k, 0)
                    if (day != null && n > 0) map[day] = n
                }
                outCounts[id] = map
            }
        }
    }
}
