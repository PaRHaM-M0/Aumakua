package com.aumakua.app.ui.login

import org.junit.Assert.*
import org.junit.Test

class LoginBrowserPolicyTest {
    @Test fun `official login and challenge navigation stay in browser`() {
        assertFalse(LoginBrowserPolicy.blocks("https://www.instagram.com/challenge/123/", true))
        assertFalse(LoginBrowserPolicy.blocks("https://instagram.com/accounts/login/", true))
        assertTrue(LoginBrowserPolicy.blocks("https://instagram.com.evil.example/", true))
        assertTrue(LoginBrowserPolicy.blocks("https://www.instagram.com:444/", true))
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
