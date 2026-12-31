package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InstagramRefusalTest {
    @Test fun `HTTP 200 soft throttles are still rate limits`() {
        assertTrue(InstagramRefusal.isRateLimited(JSONObject("""{"status":"fail","message":"Please wait a few minutes before you try again."}""")))
        assertTrue(InstagramRefusal.isRateLimited(JSONObject("""{"errors":[{"extensions":{"code":1675004}}]}""")))
    }
    @Test fun `captions and unrelated refusals cannot cause a global rate limit`() {
        assertFalse(InstagramRefusal.isRateLimited(JSONObject("""{"status":"ok","caption":"Too many requests"}""")))
        assertFalse(InstagramRefusal.isRateLimited(JSONObject("""{"status":"fail","message":"Unsupported frame rate"}""")))
        assertFalse(InstagramRefusal.isRateLimited(JSONObject("""{"status":"fail","message":"login_required"}""")))
    }
}
