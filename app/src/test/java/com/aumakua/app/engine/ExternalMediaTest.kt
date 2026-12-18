package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExternalMediaTest {
    @Test fun `all real qualities from 360 upwards including above8k remain available`() {
        val formats = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320, 8640).map { edge ->
            JSONObject().put("format_id", "$edge").put("width", edge * 16 / 9).put("height", edge)
                .put("vcodec", "av01").put("acodec", "none")
        } + JSONObject().put("format_id", "audio").put("vcodec", "none").put("acodec", "opus")
        val root = JSONObject().put("id", "test").put("formats", org.json.JSONArray(formats))
        val media = ExternalMetadata.parse(root).single()
        assertEquals(listOf(360, 480, 720, 1080, 1440, 2160, 4320, 8640), media.resolutions(360))
        assertTrue(media.hasAudio)
        assertTrue(ExternalMetadata.selector(4320, true).contains("width=4320"))
        assertFalse(ExternalMetadata.selector(4320, true).contains("<=1080"))
    }
    @Test fun `supported URL dispatch rejects lookalike authorities and noncontent pages`() {
        assertEquals(ServiceLinks.Service.YOUTUBE, ServiceLinks.parse("https://youtu.be/BaW_jenozKc")?.service)
        assertEquals(ServiceLinks.Service.X, ServiceLinks.parse("http://x.com/a/status/123/video/2")?.service)
        assertNull(ServiceLinks.parse("https://youtube.com.attacker.invalid/watch?v=BaW_jenozKc"))
        assertNull(ServiceLinks.parse("https://user@youtube.com/watch?v=BaW_jenozKc"))
        assertNull(ServiceLinks.parse("https://youtube.com/playlist?list=123"))
        assertEquals(1, BatchLinks.parse("https://www.youtube.com/watch?v=BaW_jenozKc").urls.size)
    }
    @Test fun `threads chooses exact post not quoted post and keeps every progressive quality`() {
        val html = """<script>{"media":{"code":"TARGET","pk":"12","user":{"username":"owner"},
          "video_versions":[{"url":"https://video.cdninstagram.com/720.mp4?sig=x","width":1280,"height":720},
          {"url":"https://video.cdninstagram.com/1080.mp4?sig=y","width":1920,"height":1080}],
          "quoted_post":{"code":"OTHER","user":{"username":"other"},"video_versions":[]}}}</script>"""
        val media = ThreadsPublic.parse(html, "TARGET").single()
        assertEquals(listOf(720, 1080), media.resolutions(1))
        assertEquals("owner", media.owner)
        assertEquals(2, media.directVariants.size)
    }
}
