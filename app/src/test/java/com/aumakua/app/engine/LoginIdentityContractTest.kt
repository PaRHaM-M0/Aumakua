package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class LoginIdentityContractTest {
    @Test fun `edit form must supply its own numeric identity`() {
        assertEquals("123", LoginIdentity.parse(200, """{"form_data":{"user_id":"123","username":"sample"}}""", "123").id)
        for (body in listOf("""{"form_data":{"username":"sample"}}""", """{"form_data":{"user_id":"456","username":"sample"}}""",
            """{"form_data":{"user_id":"opaque","username":"sample"}}""", "<html>login</html>")) {
            try { LoginIdentity.parse(200, body, "123"); fail() } catch (_: AppError.LoginRequired) { }
        }
    }
    @Test fun `security refusals cannot become identity success`() {
        try { LoginIdentity.parse(429, "", "123"); fail() } catch (_: AppError.RateLimited) { }
        try { LoginIdentity.parse(200, """{"message":"challenge_required"}""", "123"); fail() } catch (_: AppError.Challenge) { }
        try { LoginIdentity.parse(200, """{"errors":[{"code":1675004}]}""", "123"); fail() } catch (_: AppError.RateLimited) { }
        // 401 must classify as a login refusal (retry-stopping), never as a
        // retryable Unknown — an Unknown verdict re-arms the verify loop.
        try { LoginIdentity.parse(401, "", "123"); fail() } catch (_: AppError.LoginRequired) { }
    }
    @Test fun `redirected verify fetch classifies by final url, not transport status`() {
        // The verifier follows redirects now; a 200 login page reached through a
        // redirect must be LoginRequired, never a parsed identity.
        try {
            LoginIdentity.parse(200, "<html>login</html>", "123",
                "https://www.instagram.com/accounts/login/?next=%2F"); fail()
        } catch (_: AppError.LoginRequired) { }
        try {
            LoginIdentity.parse(200, "{}", "123", "https://evil.example/steal"); fail()
        } catch (_: AppError.LoginRequired) { }
        try {
            LoginIdentity.parse(200, """{"message":"challenge_required"}""", "123",
                "https://www.instagram.com/challenge/abc/"); fail()
        } catch (_: AppError.Challenge) { }
        // A same-origin final URL with a real user still parses normally.
        assertEquals("123", LoginIdentity.parse(200,
            """{"user":{"pk":"123","username":"sample"}}""", "123",
            "https://www.instagram.com/api/v1/accounts/current_user/?edit=true").id)
    }
}
