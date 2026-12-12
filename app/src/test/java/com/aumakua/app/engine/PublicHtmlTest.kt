package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class PublicHtmlTest {
    private val kind = LinkParser.Parsed.Post.Kind.REEL
    @Test fun `modern data-sjs mobile media is extracted without a session`() {
        val html = """<a>Login</a><script type="application/json" data-sjs>
            {"require":[["ScheduledServerJS","handle",null,[{"data":{"xig_polaris_media":{
              "if_not_gated_logged_out":{"id":"123","code":"Example","media_type":2,
              "caption":{"text":"public caption"},"user":{"username":"sample"},
              "video_versions":[{"url":"https://cdn.example/video.mp4","width":1080,"height":1920}],
              "image_versions2":{"candidates":[{"url":"https://cdn.example/poster.jpg","width":1080,"height":1920}]}}
            }}}]]]]}</script>"""
        val post = EmbedResolver().postFromHtml(html, "Example", kind)
        assertNotNull(post)
        assertTrue(post!!.items.first().isVideo)
        assertEquals("public caption", post.caption)
        assertEquals("https://cdn.example/video.mp4", post.items.first().videoVariants.first().url)
    }
    @Test fun `login link is not enough to reject a public legacy post`() {
        val html = """Login <script>window._sharedData = {"shortcode_media":{"id":"123","shortcode":"Example","is_video":true,"video_url":"https://cdn.example/video.mp4","display_url":"https://cdn.example/image.jpg"}};</script>"""
        assertNotNull(EmbedResolver().postFromHtml(html, "Example", kind))
    }
    @Test fun `reel poster is never returned as a downloaded video`() {
        val html = """<meta property="og:image" content="https://cdn.example/poster.jpg">"""
        assertNull(EmbedResolver().postFromHtml(html, "Example", kind))
    }
    @Test fun `unrelated recommended media is not downloaded under requested code`() {
        val html = """<script type="application/json">{"id":"12","code":"Other","video_url":"https://cdn.example/other.mp4"}</script>"""
        assertNull(EmbedResolver().postFromHtml(html, "Example", kind))
    }
}
