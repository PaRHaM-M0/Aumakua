package com.aumakua.app.work

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class ConnectionFailuresTest {
    @Test fun `only transient connection problems remain queued not storage TLS or server refusals`() {
        for (error in listOf(AppError.Network, java.net.SocketTimeoutException(), java.net.UnknownHostException(), java.net.SocketException(), java.io.EOFException()))
            assertTrue(transientConnectionFailure(error))
        for (error in listOf(AppError.RateLimited, AppError.LoginRequired, AppError.PrivateContent, java.io.IOException("disk full"), javax.net.ssl.SSLHandshakeException("invalid certificate")))
            assertFalse(transientConnectionFailure(error))
    }
}
