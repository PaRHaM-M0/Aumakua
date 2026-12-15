package com.aumakua.app.work

import com.aumakua.app.core.AppError

/** Never classify disk errors, HTTP refusals or invalid TLS certificates as connectivity. */
internal fun transientConnectionFailure(error: Throwable): Boolean = error == AppError.Network ||
    error is java.net.SocketException || error is java.net.SocketTimeoutException ||
    error is java.net.UnknownHostException || error is java.io.EOFException

/** Bounded delayed retry only for throttling, never authentication/verification denial. */
internal fun retryThrottled(error: Throwable, attempt: Int): Boolean = attempt < 3 &&
    (error == AppError.RateLimited || error is AppError.ExternalAccessBlocked && error.stage == "rate-limit")
