package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class InstagramAccessPolicyTest {
    @Test fun `anonymous public stories do not hit account consent or login gates`() {
        assertFalse(InstagramAccessPolicy.collectionNeedsAccount("story", false))
        assertFalse(InstagramAccessPolicy.collectionNeedsAccount("stories", false))
        assertTrue(InstagramAccessPolicy.collectionNeedsAccount("stories", true))
        assertFalse(InstagramAccessPolicy.collectionNeedsAccount("highlight", false))
        assertFalse(InstagramAccessPolicy.collectionNeedsAccount("highlights", false))
    }
    @Test fun `public content never selects account credentials even when logged in and following`() {
        for (loggedIn in listOf(false, true)) for (following in listOf(false, true))
            assertEquals(InstagramAccessPolicy.Route.GUEST, InstagramAccessPolicy.route(true, false, loggedIn, following))
    }
    @Test fun `unknown privacy never grants authenticated fallback`() {
        try { InstagramAccessPolicy.route(false, false, true, true); fail("unknown privacy") }
        catch (_: AppError.PublicAccessBlocked) { }
    }
    @Test fun `private content requires login and actual following`() {
        try { InstagramAccessPolicy.route(true, true, false, true); fail("needs login") }
        catch (_: AppError.LoginRequired) { }
        try { InstagramAccessPolicy.route(true, true, true, false); fail("needs following") }
        catch (_: AppError.PrivateContent) { }
        assertEquals(InstagramAccessPolicy.Route.FOLLOWED_PRIVATE, InstagramAccessPolicy.route(true, true, true, true))
    }
}
