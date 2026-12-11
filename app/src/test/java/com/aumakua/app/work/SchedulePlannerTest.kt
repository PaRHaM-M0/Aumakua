package com.aumakua.app.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SchedulePlannerTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        Calendar.getInstance(utc).apply {
            set(y, mo - 1, d, h, mi, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `same day target in the future schedules today`() {
        // Monday 2026-01-05 08:00 UTC → target 23:30 same day (mask = every day).
        val from = at(2026, 1, 5, 8, 0)
        val delay = SchedulePlanner.delayFor(23, 30, SchedulePlanner.MASK_ALL, from, utc)
        assertEquals(15 * 3600_000L + 30 * 60_000L, delay)
    }

    @Test
    fun `target already passed schedules tomorrow`() {
        val from = at(2026, 1, 5, 20, 0)
        val delay = SchedulePlanner.delayFor(9, 0, SchedulePlanner.MASK_ALL, from, utc)
        assertEquals(13 * 3600_000L, delay)
    }

    @Test
    fun `day not allowed jumps to next allowed day`() {
        // Monday 07:00 → only Tuesday (bit index 2) allowed → next run Tue 10:00.
        val from = at(2026, 1, 5, 7, 0)
        val tuesdayOnly = 1 shl 2
        val delay = SchedulePlanner.delayFor(10, 0, tuesdayOnly, from, utc)
        assertEquals(27 * 3600_000L, delay)
    }

    @Test
    fun `empty mask has no run`() {
        assertNullCompat(SchedulePlanner.nextRun(12, 0, 0, 0L, utc))
        // delayFor must not crash on an empty mask.
        assertTrue(SchedulePlanner.delayFor(12, 0, 0, 0L, utc) > 0)
    }

    private fun assertNullCompat(v: Long?) {
        assertTrue(v == null)
    }

    @Test
    fun `days mask roundtrip uses zero-based day bits`() {
        val days = setOf(0, 2, 5) // Sun, Tue, Fri
        val mask = SchedulePlanner.maskForDays(days)
        assertEquals(days, SchedulePlanner.daysFromMask(mask))
        assertEquals(SchedulePlanner.MASK_ALL, SchedulePlanner.maskForDays((0..6).toSet()))
    }

    @Test
    fun `isEnabledOn maps calendar day of week`() {
        // Calendar.SUNDAY == 1 → bit 0.
        assertTrue(SchedulePlanner.isEnabledOn(1 shl 0, Calendar.SUNDAY))
        assertFalse(SchedulePlanner.isEnabledOn(1 shl 0, Calendar.MONDAY))
        assertTrue(SchedulePlanner.isEnabledOn(1 shl 6, Calendar.SATURDAY))
        assertTrue(SchedulePlanner.isEnabledOn(SchedulePlanner.MASK_ALL, Calendar.WEDNESDAY))
    }

    @Test
    fun `next run gives the configured clock time`() {
        val from = at(2026, 1, 5, 8, 0)
        val next = SchedulePlanner.nextRun(10, 30, SchedulePlanner.MASK_ALL, from, utc)
        assertNotNull(next)
        val cal = Calendar.getInstance(utc).apply { timeInMillis = next!! }
        assertEquals(10, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
        assertEquals(5, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `next run skips disallowed weekdays`() {
        // From Monday, mask = Fridays only (bit 5) → next run is Friday.
        val from = at(2026, 1, 5, 8, 0)
        val fridayOnly = 1 shl 5
        val next = SchedulePlanner.nextRun(9, 0, fridayOnly, from, utc)
        assertNotNull(next)
        val cal = Calendar.getInstance(utc).apply { timeInMillis = next!! }
        assertEquals(Calendar.FRIDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `delay is never negative`() {
        val from = at(2026, 1, 5, 10, 0)
        val delay = SchedulePlanner.delayFor(10, 0, SchedulePlanner.MASK_ALL, from, utc)
        assertTrue("delay=$delay", delay >= 0)
    }
}
