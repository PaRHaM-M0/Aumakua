package com.aumakua.app.ui.login

import org.junit.Assert.assertEquals
import org.junit.Test

class LoginAttemptGateTest {
    private val cookies = mapOf("sessionid" to "synthetic", "ds_user_id" to "123")
    @Test fun transientNavigationFailureDoesNotPermanentlyBlockSameCookies() {
        val gate = LoginAttemptGate()
        assertEquals(LoginAttemptGate.Decision.ALLOW, gate.acquire(cookies, 0, false))
        assertEquals(LoginAttemptGate.Decision.WAIT, gate.acquire(cookies, 1000, false))
        assertEquals(LoginAttemptGate.Decision.ALLOW, gate.acquire(cookies, 30_000, false))
        assertEquals(LoginAttemptGate.Decision.ALLOW, gate.acquire(cookies, 60_000, false))
        assertEquals(LoginAttemptGate.Decision.STOP, gate.acquire(cookies, 90_000, false))
        assertEquals(LoginAttemptGate.Decision.ALLOW, gate.acquire(cookies, 90_000, true))
    }
    @Test fun rejectionStopsAutomaticRequestsEvenAfterCooldown() {
        val gate = LoginAttemptGate()
        gate.acquire(cookies, 0, false)
        gate.refused(false, 0)
        assertEquals(LoginAttemptGate.Decision.STOP, gate.acquire(cookies, 120_000, false))
        assertEquals(LoginAttemptGate.Decision.ALLOW, gate.acquire(cookies, 120_000, true))
    }
    @Test fun changedCookiesCannotBypassRateLimit() {
        val gate = LoginAttemptGate()
        gate.acquire(cookies, 0, false)
        gate.refused(true, 0)
        assertEquals(LoginAttemptGate.Decision.WAIT, gate.acquire(cookies + ("sessionid" to "changed"), 1000, true))
        assertEquals(LoginAttemptGate.Decision.STOP, gate.acquire(cookies, 60_000, false))
        assertEquals(LoginAttemptGate.Decision.ALLOW, gate.acquire(cookies, 60_000, true))
    }
}
