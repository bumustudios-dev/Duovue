package com.bumustudios.dualcam.data

import java.util.Calendar
import java.util.TimeZone

/**
 * "Days": the app's own pictures by calendar day, read from what is in the phone's gallery. No database and no count of
 * missed days: a day either has a picture or it is an ordinary empty cell. Plain numbers in, plain numbers out.
 */
object Days {
    /** A calendar day as year * 10000 + month * 100 + day (month 1..12), in [tz]. */
    fun dayKey(millis: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(tz).apply { timeInMillis = millis }
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }

    fun monthKey(dayKey: Int): Int = dayKey / 100

    /** One cell of the month grid: the day number, or 0 for the blanks before the first day. */
    data class Cell(val day: Int, val index: Int?)

    /**
     * The grid of [year]-[month] (1..12) with weeks starting on [firstDayOfWeek] (a Calendar constant): leading blanks, then
     * every day. [pictureOf] gives the index of the day's picture in the caller's list (the newest of that day), or null.
     */
    fun monthGrid(year: Int, month: Int, firstDayOfWeek: Int, pictureOf: (dayKey: Int) -> Int?): List<Cell> {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(year, month - 1, 1) }
        val lead = (c.get(Calendar.DAY_OF_WEEK) - firstDayOfWeek + 7) % 7
        val days = c.getActualMaximum(Calendar.DAY_OF_MONTH)
        return List(lead) { Cell(0, null) } + (1..days).map { d -> Cell(d, pictureOf(year * 10000 + month * 100 + d)) }
    }

    /**
     * The newest item of each day. [times] are the items' times, newest first (as the gallery lists them); the result maps a
     * day to the index of its newest item.
     */
    fun newestPerDay(times: List<Long>, tz: TimeZone = TimeZone.getDefault()): Map<Int, Int> {
        val out = LinkedHashMap<Int, Int>()
        for ((i, t) in times.withIndex()) out.putIfAbsent(dayKey(t, tz), i)
        return out
    }

    /** The film of a month: one picture a day, oldest first. [byDay] is [newestPerDay] restricted to photographs. */
    fun filmOrder(byDay: Map<Int, Int>, year: Int, month: Int): List<Int> =
        byDay.filterKeys { monthKey(it) == year * 100 + month }.toSortedMap().values.toList()

    /** A film needs at least this many pictures. Fewer: the screen says how many are needed, plainly. */
    const val FILM_MIN = 3
    /** Milliseconds each picture stays, and the cross-fade into the next one. */
    const val FILM_PICTURE_MS = 1500L
    const val FILM_FADE_MS = 300L

    fun filmSeconds(pictures: Int): Int = ((pictures * FILM_PICTURE_MS + 500) / 1000).toInt()

    enum class Memory { YEAR_AGO, MONTH_AGO, LATEST, NONE }

    /**
     * What the home screen widget shows today: the picture of this day a year ago, else of this day a month ago, else the
     * latest one. Never a blame for a day without a picture.
     */
    fun memory(byDay: Map<Int, Int>, today: Int): Pair<Memory, Int?> {
        val y = today / 10000; val m = today / 100 % 100; val d = today % 100
        byDay[(y - 1) * 10000 + m * 100 + d]?.let { return Memory.YEAR_AGO to it }
        val pm = if (m == 1) (y - 1) * 10000 + 12 * 100 + d else y * 10000 + (m - 1) * 100 + d
        byDay[pm]?.let { return Memory.MONTH_AGO to it }
        val latest = byDay.keys.maxOrNull() ?: return Memory.NONE to null
        return Memory.LATEST to byDay[latest]
    }
}

/** The daily reminder: off until the person turns it on, a local notice, at most one a day, none on a day with a picture. */
object ReminderMath {
    /** The next time the reminder may ring: today at [minutesOfDay] if that is still ahead of [now], else tomorrow. */
    fun nextAt(now: Long, minutesOfDay: Int, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, minutesOfDay / 60); set(Calendar.MINUTE, minutesOfDay % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }

    /** May a notice be shown now? Only when the reminder is on, today has no picture yet, and none was shown today. */
    fun shouldNotify(on: Boolean, todayHasPicture: Boolean, lastNoticeDay: Int, today: Int): Boolean = on && !todayHasPicture && lastNoticeDay != today

    const val DEFAULT_MINUTES = 20 * 60
}
