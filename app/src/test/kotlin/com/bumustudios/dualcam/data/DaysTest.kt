package com.bumustudios.dualcam.data

import com.bumustudios.dualcam.camera.StorageMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DaysTest {
    private fun at(tz: TimeZone, y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
        Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    @Test fun aDayIsTheDayWhereThePersonIs() {
        val yangon = TimeZone.getTimeZone("Asia/Yangon"); val la = TimeZone.getTimeZone("America/Los_Angeles")
        val t = at(yangon, 2027, 1, 1, 0, 30)          // half past midnight in Yangon on 1 January
        assertEquals(20270101, Days.dayKey(t, yangon))
        assertEquals(20261231, Days.dayKey(t, la))      // still New Year's Eve in Los Angeles
    }

    @Test fun eachDayKeepsItsNewestItem() {
        val tz = TimeZone.getTimeZone("UTC")
        val times = listOf(at(tz, 2027, 1, 3, 18), at(tz, 2027, 1, 3, 9), at(tz, 2027, 1, 1, 12))   // newest first
        assertEquals(mapOf(20270103 to 0, 20270101 to 2), Days.newestPerDay(times, tz))
    }

    @Test fun theMonthGridStartsOnTheRightWeekdayAndHasEveryDay() {
        // 1 January 2027 is a Friday
        val monday = Days.monthGrid(2027, 1, Calendar.MONDAY) { null }
        assertEquals(4, monday.takeWhile { it.day == 0 }.size)
        assertEquals(31, monday.count { it.day > 0 })
        val sunday = Days.monthGrid(2027, 1, Calendar.SUNDAY) { null }
        assertEquals(5, sunday.takeWhile { it.day == 0 }.size)
        assertEquals(28, Days.monthGrid(2027, 2, Calendar.MONDAY) { null }.count { it.day > 0 })
        assertEquals(29, Days.monthGrid(2028, 2, Calendar.MONDAY) { null }.count { it.day > 0 })
        val withOne = Days.monthGrid(2027, 1, Calendar.MONDAY) { if (it == 20270119) 7 else null }
        assertEquals(7, withOne.first { it.day == 19 }.index)
    }

    @Test fun theFilmTakesOnePictureADayOldestFirstAndNeedsThree() {
        val byDay = mapOf(20270103 to 0, 20270102 to 4, 20270101 to 9, 20261231 to 12, 20270201 to 20)
        assertEquals(listOf(9, 4, 0), Days.filmOrder(byDay, 2027, 1))
        assertEquals(listOf(12), Days.filmOrder(byDay, 2026, 12))
        assertEquals(3, Days.FILM_MIN)
        assertEquals(5, Days.filmSeconds(3))
        assertEquals(23, Days.filmSeconds(15))
    }

    @Test fun theWidgetShowsAYearAgoThenAMonthAgoThenTheLatestAndNeverBlames() {
        val byDay = mapOf(20260119 to 1, 20261219 to 2, 20270110 to 3)
        assertEquals(Days.Memory.YEAR_AGO to 1, Days.memory(byDay, 20270119))
        assertEquals(Days.Memory.MONTH_AGO to 2, Days.memory(byDay - 20260119, 20270119))
        assertEquals(Days.Memory.LATEST to 3, Days.memory(mapOf(20270110 to 3), 20270119))
        assertEquals(Days.Memory.NONE to null, Days.memory(emptyMap(), 20270119))
        // January looks back to December of the year before
        assertEquals(Days.Memory.MONTH_AGO to 5, Days.memory(mapOf(20261205 to 5), 20270105))
    }

    @Test fun theReminderRingsAtMostOnceADayAndNotOnADayWithAPicture() {
        assertFalse("off by default means never", ReminderMath.shouldNotify(false, todayHasPicture = false, lastNoticeDay = 0, today = 20270119))
        assertTrue(ReminderMath.shouldNotify(true, todayHasPicture = false, lastNoticeDay = 20270118, today = 20270119))
        assertFalse(ReminderMath.shouldNotify(true, todayHasPicture = true, lastNoticeDay = 20270118, today = 20270119))
        assertFalse(ReminderMath.shouldNotify(true, todayHasPicture = false, lastNoticeDay = 20270119, today = 20270119))
    }

    @Test fun theNextReminderIsTodayIfStillAheadElseTomorrow() {
        val tz = TimeZone.getTimeZone("Europe/Istanbul")
        val morning = at(tz, 2027, 1, 19, 9); val night = at(tz, 2027, 1, 19, 21)
        assertEquals(at(tz, 2027, 1, 19, 20), ReminderMath.nextAt(morning, 20 * 60, tz))
        assertEquals(at(tz, 2027, 1, 20, 20), ReminderMath.nextAt(night, 20 * 60, tz))
        assertEquals(at(tz, 2027, 1, 20, 20), ReminderMath.nextAt(at(tz, 2027, 1, 19, 20), 20 * 60, tz))
    }

    @Test fun storageWarnsThenStopsAndCountsTheMinutesThatFit() {
        val mb = 1024L * 1024
        assertEquals(StorageMath.Room.OK, StorageMath.room(2000 * mb))
        assertEquals(StorageMath.Room.LOW, StorageMath.room(199 * mb))
        assertEquals(StorageMath.Room.FULL, StorageMath.room(49 * mb))
        // 8 Mbit/s video with sound: about 61 MB a minute
        val bps = StorageMath.bitsPerSecond(listOf(8_000_000), hasAudio = true)
        assertEquals(8_128_000, bps)
        assertEquals(50, StorageMath.minutesLeft(3000 * mb, bps))
        assertEquals(0, StorageMath.minutesLeft(40 * mb, bps))
        assertEquals(999, StorageMath.minutesLeft(900_000 * mb, bps))
    }

    /** The day of a picture comes from its name, whatever the media library says about when it was "added". */
    @Test
    fun theNameKeepsTheMomentOfAPicture() {
        val tz = java.util.TimeZone.getTimeZone("Asia/Yangon")
        val t = 1_798_000_000_000L
        val n = com.bumustudios.dualcam.camera.Naming
        assertEquals(t / 1000 * 1000, n.timeOf(n.photoName(t, tz), tz))
        assertEquals(t / 1000 * 1000, n.timeOf(n.videoName(t, tz, "_film"), tz))
        assertEquals(t / 1000 * 1000, n.timeOf(n.withCollisionSuffix(n.videoName(t, tz, "_back"), 2), tz))
        assertEquals(null, n.timeOf("holiday.jpg", tz))
        assertEquals(null, n.timeOf("IMG_Duovue_20269999_999999.jpg", tz))
    }
}
