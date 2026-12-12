package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PublicProfileHtmlTest {
    @Test fun `public Relay profile gets exact counts and highest returned avatar before API`() {
        val html = """<script type="application/json" data-sjs>{"require":[["ScheduledServerJS",{"__bbox":{"result":{"data":{"user":{
            "id":"123","username":"sample","is_private":false,"edge_followed_by":{"count":4567},"edge_follow":{"count":12},
            "profile_pic_url":"https://cdn.example/small.jpg",
            "hd_profile_pic_versions":[{"url":"https://cdn.example/large.jpg?x=1&signed=y","width":1080,"height":1080}]}}}}}]]}</script>"""
        val p = PublicProfileHtml.parse(html, "sample")!!
        assertFalse(p.isPrivate)
        assertTrue(p.privacyKnown)
        assertEquals(4567L, p.followerCount)
        assertEquals("https://cdn.example/large.jpg?x=1&signed=y", p.avatarUrl)
    }
    @Test fun `OpenGraph photo is usable without inventing privacy identity or rounded counts`() {
        val html = """<meta content='https://www.instagram.com/sample/' property='og:url'>
            <meta property="og:image" content="https://cdn.example/photo.jpg?x=1&amp;sig=abc">
            <meta property="og:description" content="12K Followers, 12 Following">"""
        val p = PublicProfileHtml.parse(html, "sample")!!
        assertEquals("https://cdn.example/photo.jpg?x=1&sig=abc", p.avatarUrl)
        assertNull(p.followerCount)
        assertFalse(p.privacyKnown)
        assertTrue(p.isPrivate) // conservative browsing gate, NOT a claim of actual privacy
        assertEquals("sample", ProfileMedia.avatar(p).ownerUsername)
    }
    @Test fun `login page or unrelated account cannot supply someones avatar`() {
        assertNull(PublicProfileHtml.parse("""<meta property="og:image" content="https://example.com/logo.jpg">""", "sample"))
        val html = """<script type="application/json">{"user":{"id":"9","username":"someone_else","is_private":false,"profile_pic_url":"https://cdn.example/a.jpg"}}</script>"""
        assertNull(PublicProfileHtml.parse(html, "sample"))
    }
    @Test fun `escaped JSON parse profile is decoded once`() {
        val user = """{"user":{"id":"4","username":"sample","is_private":true,"profile_pic_url":"https://cdn.example/a.jpg"}}"""
        val html = "<script>JSON.parse(" + JSONObject.quote(user) + ");</script>"
        assertEquals("4", PublicProfileHtml.parse(html, "sample")?.id)
    }
    @Test fun `later HD record for same account wins over first thumbnail without mixing identity`() {
        val html = """<script>{"user":{"id":"123","username":"sample","is_private":false,
            "profile_pic_url":"https://cdn.example/s150x150/avatar.jpg?sig=small"}}</script>
            <script>{"user":{"username":"sample","hd_profile_pic_url_info":{
            "url":"https://cdn.example/original.jpg?sig=unchanged","width":1080,"height":1080}}}</script>
            <script>{"user":{"username":"other","profile_pic_url_hd":"https://cdn.example/s2048x2048/other.jpg"}}</script>"""
        val profile = PublicProfileHtml.parse(html, "sample")!!
        assertEquals("123", profile.id)
        assertFalse(profile.isPrivate)
        assertEquals("https://cdn.example/original.jpg?sig=unchanged", profile.avatarUrl)
    }
}
