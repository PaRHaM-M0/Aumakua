package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class LoginIdentityContractTest {
    @org.junit.Test fun unsupportedViewerEndpointIsNotAMissingSearchTarget() {
        for (status in listOf(404, 405)) {
            try { LoginIdentity.parse(status, "", "123"); org.junit.Assert.fail() }
            catch (error: AppError.PublicAccessBlocked) {
                // Expected: this is endpoint access failure, not a target lookup.
                org.junit.Assert.assertNotNull(error)
            }
        }
    }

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
    }
}
