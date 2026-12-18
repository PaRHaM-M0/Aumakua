package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProfileParserTest {
    @Test fun `private public metadata preserves real counts and largest returned avatar`() {
        val p = ProfileParser.parse(JSONObject("""{"id":"123","username":"sample","is_private":true,
            "edge_followed_by":{"count":1520},"edge_follow":{"count":52},
            "hd_profile_pic_url_info":{"url":"https://cdn.example/320.jpg","width":320,"height":320},
            "hd_profile_pic_versions":[{"url":"https://cdn.example/1080.jpg","width":1080,"height":1080}],
            "profile_pic_url":"https://cdn.example/150.jpg"}"""), "sample")
        assertTrue(p.isPrivate)
        assertEquals(1520L, p.followerCount)
        assertEquals(52L, p.followingCount)
        assertEquals("https://cdn.example/1080.jpg", p.avatarUrl)
        assertEquals(1080L * 1080, p.avatarPixels)
    }
    @Test fun `missing or malformed counts are unavailable not invented zero`() {
        val p = ProfileParser.parse(JSONObject("""{"id":"123","is_private":false,"follower_count":"unknown","following_count":0}"""), "sample")
        assertNull(p.followerCount)
        assertNull(p.mediaCount)
        assertEquals(0L, p.followingCount)
    }
    @Test(expected = AppError.PublicAccessBlocked::class)
    fun `unknown privacy must not be assumed public`() {
        ProfileParser.parse(JSONObject("""{"id":"123","username":"sample"}"""), "sample")
    }
    @Test fun `bootstrap modules are decoded as JSON rather than fixed token strings`() {
        val html = """<script>["LSD",[],{"token":"actual-token"},123];["SiteData",[],{"hsi":"123"},2];</script>"""
        assertEquals("actual-token", PublicInstagramClient.module(html, "LSD")?.getString("token"))
        assertEquals("123", PublicInstagramClient.module(html, "SiteData")?.getString("hsi"))
    }
}
