package com.aumakua.app.work

import java.util.Calendar
import java.util.TimeZone

/**
 * Computes the next run instant for a schedule (custom hour/minute +
 * days-of-week mask). Pure logic — unit tested.
 * Day bits: 0 = Sunday … 6 = Saturday (matches Calendar.DAY_OF_WEEK - 1).
 */
object SchedulePlanner {

    const val MASK_ALL = 0b1111111

    fun maskForDays(days: Set<Int>): Int =
        days.fold(0) { acc, d -> acc or (1 shl (d % 7)) }

    fun daysFromMask(mask: Int): Set<Int> =
        (0 until 7).filter { (mask shr it) and 1 == 1 }.toSet()

    fun isEnabledOn(mask: Int, dayOfWeek: Int): Boolean {
        val bit = (dayOfWeek + 6) % 7 // Calendar.DAY_OF_WEEK(1=Sun) → bit index
        return (mask shr bit) and 1 == 1
    }

    /**
     * Next run at/after [fromMillis] where the local time is [hour]:[minute]
     * on any day whose bit is set in [daysMask].
     * @return epoch millis, or null if the mask is empty.
     */
    fun nextRun(
        hour: Int,
        minute: Int,
        daysMask: Int,
        fromMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long? {
        if (daysMask == 0) return null
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = fromMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // Try today..+7 days
        for (add in 0..7) {
            val c = cal.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, add)
            if (isEnabledOn(daysMask, c.get(Calendar.DAY_OF_WEEK)) &&
                c.timeInMillis > fromMillis
            ) {
                return c.timeInMillis
            }
            // Also allow "now" if it matches and we're in the same minute
            if (add == 0 && isEnabledOn(daysMask, c.get(Calendar.DAY_OF_WEEK)) &&
                c.timeInMillis == fromMillis
            ) {
                return c.timeInMillis
            }
        }
        return null
    }

    /** Delay in millis until the next run (never negative). */
    fun delayFor(hour: Int, minute: Int, daysMask: Int, fromMillis: Long, tz: TimeZone): Long {
        val next = nextRun(hour, minute, daysMask, fromMillis, tz) ?: return Long.MAX_VALUE / 4
        return (next - fromMillis).coerceAtLeast(0L)
    }
}
