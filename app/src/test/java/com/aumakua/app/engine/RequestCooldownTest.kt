package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class RequestCooldownTest {
    @Test fun `retry after accepts delta seconds and HTTP date`() {
        val now = 1_700_000_000_000L
        assertEquals(now + 90_000, RetryAfter.deadline("90", now))
        assertEquals(1_700_000_100_000L, RetryAfter.deadline("Tue, 14 Nov 2023 22:15:00 GMT", now))
        assertEquals(now + 60_000, RetryAfter.deadline("invalid", now))
        assertEquals(now + 172_800_000, RetryAfter.deadline("172800", now))
    }
    @Test fun `overflow cannot turn a server wait into an expired deadline`() {
        assertEquals(Long.MAX_VALUE, RetryAfter.deadline(Long.MAX_VALUE.toString(), 1000))
        assertEquals(Long.MAX_VALUE, RetryAfter.deadline("999999999999999999999999", 1000))
    }
    @Test fun `persisted deadline survives a new client and is never shortened`() {
        var now = 1000L
        var saved = 0L
        val first = RequestCooldown({ now }, { saved }, { saved = it })
        first.record("7200")
        val restarted = RequestCooldown({ now }, { saved }, { saved = it })
        assertEquals(7_200_000L, restarted.remainingMillis())
        restarted.record("1")
        assertEquals(7_200_000L, restarted.remainingMillis())
        now += 7_200_000
        assertEquals(0L, restarted.remainingMillis())
    }
}
