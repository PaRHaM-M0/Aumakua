package com.aumakua.app.ui.login

import org.junit.Assert.*
import org.junit.Test

class LoginBrowserPolicyTest {
    @org.junit.Test fun mobileBrowserUaKeepsRealChromiumWithoutEmbeddedMarkers() {
        val actual = "Mozilla/5.0 (Linux; Android 13; Pixel; wv) AppleWebKit/537.36 Version/4.0 Chrome/139.0.0.0 Mobile Safari/537.36"
        val ua = LoginBrowserPolicy.mobileUserAgent(actual)
        org.junit.Assert.assertFalse(ua.contains("; wv"))
        org.junit.Assert.assertFalse(ua.contains("Version/4.0"))
        org.junit.Assert.assertTrue(ua.contains("Chrome/139.0.0.0"))
        org.junit.Assert.assertEquals(ua, LoginBrowserPolicy.mobileUserAgent(ua))
    }

    @Test fun `official login and challenge navigation stay in browser`() {
        assertFalse(LoginBrowserPolicy.blocks("https://www.instagram.com/challenge/123/", true))
        assertFalse(LoginBrowserPolicy.blocks("https://instagram.com/accounts/login/", true))
        assertTrue(LoginBrowserPolicy.blocks("https://instagram.com.evil.example/", true))
        assertTrue(LoginBrowserPolicy.blocks("https://www.instagram.com:444/", true))
    }
    @Test fun `official Facebook sign in is not a silently blocked button`() {
        for (host in listOf("facebook.com", "www.facebook.com", "m.facebook.com"))
            assertFalse(LoginBrowserPolicy.blocks("https://$host/login/", true))
        assertTrue(LoginBrowserPolicy.blocks("https://www.facebook.com.evil.example/", true))
        assertTrue(LoginBrowserPolicy.blocks("https://evil.facebook.com/", true))
        assertTrue(LoginBrowserPolicy.blocks("http://www.facebook.com/login/", true))
    }
    @Test fun `HTTPS challenge frames render without allowing foreign main frame or insecure schemes`() {
        assertFalse(LoginBrowserPolicy.blocks("https://www.google.com/recaptcha/api2/anchor", false))
        assertTrue(LoginBrowserPolicy.blocks("https://www.google.com/recaptcha/api2/anchor", true))
        for (url in listOf("http://www.instagram.com/", "file:///sdcard/x", "javascript:alert(1)", "intent://login", "https://user@www.instagram.com/")) {
            assertTrue(LoginBrowserPolicy.blocks(url, true))
            assertTrue(LoginBrowserPolicy.blocks(url, false))
        }
    }
}
