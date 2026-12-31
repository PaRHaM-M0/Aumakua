package com.aumakua.app.engine

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Retry-After is either delta-seconds or an HTTP date. Never shorten a valid server wait.
 * Deadlines, not credentials/request URLs, may be persisted by the caller.
 */
object RetryAfter {
    fun deadline(value: String?, now: Long, fallbackMillis: Long = 60_000): Long {
        val text = value?.trim().orEmpty()
        val numeric = text.isNotEmpty() && text.all { it in '0'..'9' }
        val seconds = text.takeIf { numeric }?.toLongOrNull()
        if (numeric && seconds == null) return Long.MAX_VALUE
        if (seconds != null) {
            val delay = if (seconds > (Long.MAX_VALUE - now) / 1000) Long.MAX_VALUE - now else seconds * 1000
            return now + maxOf(1000L, delay).coerceAtMost(Long.MAX_VALUE - now)
        }
        val date = runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
        return if (date != null && date > now) date else now + fallbackMillis
    }
}

class RequestCooldown(private val clock: () -> Long = System::currentTimeMillis,
    private val read: () -> Long = { 0L }, private val write: (Long) -> Unit = {}) {
    private var localDeadline = 0L
    @Synchronized fun until(): Long = maxOf(localDeadline, read())
    @Synchronized fun remainingMillis(): Long = (until() - clock()).coerceAtLeast(0)
    @Synchronized fun record(retryAfter: String?) {
        localDeadline = maxOf(until(), RetryAfter.deadline(retryAfter, clock()))
        write(localDeadline)
    }
}
