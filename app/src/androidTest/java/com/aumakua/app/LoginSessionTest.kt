package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.engine.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoginSessionTest {
    @Test fun loginIdentityDoesNotRequireTargetPrivacySchema() {
        val profile = LoginIdentity.parse(200, """{"status":"ok","user":{"pk":123,"username":"sample"}}""", "123")
        assertEquals("sample", profile.username)
        assertFalse("Login identity must not authorize private downloads", profile.privacyKnown)
        try { LoginIdentity.parse(200, """{"user":{"pk":456,"username":"sample"}}""", "123"); fail() }
        catch (_: AppError.LoginRequired) { }
        try { LoginIdentity.parse(429, "", "123"); fail() } catch (_: AppError.RateLimited) { }
    }

    @Test fun cookieHeaderSupportsNoSpacesAndEmbeddedEquals() {
        val cookies = LoginCookies.parse("sessionid=a=b;ds_user_id=123; csrftoken=csrf")
        assertTrue(LoginCookies.ready(cookies))
        assertEquals("a=b", cookies["sessionid"])
        assertFalse(LoginCookies.ready(LoginCookies.parse("sessionid=;ds_user_id=123")))
    }

    @Test fun validatesCandidateWithoutPublishingOrDeletingSavedSession() {
        val store = SessionStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val old = SessionStore.Session("previous", "789", mapOf("sessionid" to "OLD_SYNTHETIC"))
        val cookies = mapOf("sessionid" to "NEW_SYNTHETIC", "ds_user_id" to "123", "csrftoken" to "FAKE")
        try {
            store.save(old)
            var returnedId = "123"
            val api = SessionApi(store, accountGet = { url, headers ->
                assertEquals("https://www.instagram.com/api/v1/accounts/current_user/?edit=true", url)
                assertEquals(Http.WEB_USER_AGENT, headers["User-Agent"])
                assertTrue(headers["Cookie"].orEmpty().contains("NEW_SYNTHETIC"))
                assertEquals("previous", store.username())
                Response.Builder().request(Request.Builder().url(url).build()).code(200)
                    .protocol(Protocol.HTTP_1_1).message("OK")
                    .body("""{"user":{"pk":"$returnedId","username":"sample","is_private":false}}""".toResponseBody("application/json".toMediaType())).build()
            })
            assertEquals("sample", api.validateCandidate(cookies).username)
            assertEquals(old, store.get())
            returnedId = "456"
            try { api.validateCandidate(cookies); fail("Reject mismatched browser and API identities") }
            catch (_: AppError.LoginRequired) { }
            assertEquals(old, store.get())
        } finally { store.clear() }
    }
    @Test fun browserUserAgentSurvivesEncryptedSessionAndIsReusedForAccountWebRequests() {
        val store = SessionStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val ua = "SyntheticBrowser/160 Android WebView"
        val saved = SessionStore.Session("sample", "123", mapOf("sessionid" to "SYNTHETIC", "ds_user_id" to "123"), ua)
        try {
            store.save(saved)
            assertEquals(saved, SessionStore(InstrumentationRegistry.getInstrumentation().targetContext).get())
            val client = PublicInstagramClient(account = store, accountRequest = { request ->
                assertEquals(ua, request.header("User-Agent"))
                Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1).message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType())).build()
            })
            client.publicJson("/api/v1/test/")
            store.clear()
            assertNull(store.get())
        } finally { store.clear() }
    }

}
