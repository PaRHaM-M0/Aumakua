package com.aumakua.app.ui.login

/** A navigation race must not permanently blacklist unchanged authenticated cookies.
 * Automatic retries are bounded; server refusals still stop attempts until manual retry.
 */
internal class LoginAttemptGate {
    enum class Decision { ALLOW, WAIT, STOP }
    private var identity: Map<String, String>? = null
    private var attempts = 0
    private var lastAt: Long? = null
    private var automaticStopped = false
    private var limitedUntil = 0L

    fun acquire(cookies: Map<String, String>, now: Long, manual: Boolean): Decision {
        if (now < limitedUntil) return Decision.WAIT
        if (identity != cookies) {
            identity = cookies.toMap(); attempts = 0; lastAt = null; automaticStopped = false
        }
        if (!manual && (automaticStopped || attempts >= 3)) return Decision.STOP
        val previous = lastAt
        if (previous != null && now - previous < if (manual) 5_000 else 30_000) return Decision.WAIT
        attempts++; lastAt = now
        return Decision.ALLOW
    }

    fun refused(rateLimited: Boolean, now: Long) {
        automaticStopped = true
        if (rateLimited) limitedUntil = now + 60_000
    }
}
