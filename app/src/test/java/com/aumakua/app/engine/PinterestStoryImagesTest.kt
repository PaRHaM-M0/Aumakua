package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Shape observed live in pin.it/7pL57llg8; URLs are synthetic, no signed URL fixtures. */
class PinterestStoryImagesTest {
    @Test fun `story image blocks use nested served renditions not the board cover`() {
        val data = JSONObject("""{"id":"123","images":{"orig":{"url":"https://i.pinimg.com/cover.jpg","width":100,"height":100}},
            "story_pin_data":{"pages":[{"blocks":[{"type":"story_pin_image_block","image":{"dominant_color":"#ffffff","images":{
                "small":{"url":"https://i.pinimg.com/small.jpg","width":236,"height":300},
                "orig":{"url":"https://i.pinimg.com/served.jpg","width":1000,"height":1200}}}},
                {"type":"story_pin_paragraph_block","text":"decoration"}]},
                {"blocks":[{"image":{"url":"https://i.pinimg.com/second.jpg","width":800,"height":600}}]}]}}""")
        val items = PinterestPublic.parseFeedMedia(data, "123")!!
        assertEquals(2, items.size)
        assertEquals(listOf("https://i.pinimg.com/served.jpg", "https://i.pinimg.com/second.jpg"), items.map { it.directUrl })
        assertTrue(items.all { !it.isVideo })
        assertEquals(listOf("123:0:0", "123:1:0"), items.map { it.id })
    }
    @Test fun `seven opaque story pins remain seven separate attachments`() {
        val items = (1..7).flatMap { index ->
            val id = "e1_" + "a".repeat(20) + index
            PinterestPublic.parseFeedMedia(JSONObject("""{"id":"$id","story_pin_data":{"pages":[{"blocks":[{
                "image":{"images":{"orig":{"url":"https://i.pinimg.com/$index.jpg","width":900,"height":1200}}}}]}]}}"""), id)!!
        }
        assertEquals(7, items.size)
        assertEquals(7, items.map { it.id }.distinct().size)
    }
}
