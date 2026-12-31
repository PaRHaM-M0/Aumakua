package com.aumakua.app.engine

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class SessionOriginTest {
    @Test fun `session cookie boundary is HTTPS Instagram only`() {
        for (url in listOf("https://www.instagram.com/", "https://i.instagram.com/api/v1/test/"))
            assertTrue(Http.canSendSessionCookies(url.toHttpUrl()))
        for (url in listOf("http://instagram.com/", "https://instagram.com.attacker.invalid/", "https://cdninstagram.com/",
            "https://youtube.com/", "https://example.invalid/"))
            assertFalse(Http.canSendSessionCookies(url.toHttpUrl()))
    }
}
