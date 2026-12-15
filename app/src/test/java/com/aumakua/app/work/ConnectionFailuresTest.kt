package com.aumakua.app.work

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class ConnectionFailuresTest {
    @Test fun `throttling retries are bounded and never retry verification or login`() {
        assertTrue(retryThrottled(AppError.RateLimited, 0))
        assertTrue(retryThrottled(AppError.ExternalAccessBlocked("rate-limit"), 2))
        assertFalse(retryThrottled(AppError.RateLimited, 3))
        for (error in listOf(AppError.LoginRequired, AppError.Challenge, AppError.PrivateContent,
            AppError.ExternalAccessBlocked("youtube-verification"), AppError.PublicAccessBlocked("public-feed-http-401")))
            assertFalse(retryThrottled(error, 0))
    }
    @Test fun `only transient connection problems remain queued not storage TLS or server refusals`() {
        for (error in listOf(AppError.Network, java.net.SocketTimeoutException(), java.net.UnknownHostException(), java.net.SocketException(), java.io.EOFException()))
            assertTrue(transientConnectionFailure(error))
        for (error in listOf(AppError.RateLimited, AppError.LoginRequired, AppError.PrivateContent, java.io.IOException("disk full"), javax.net.ssl.SSLHandshakeException("invalid certificate")))
            assertFalse(transientConnectionFailure(error))
    }
}
