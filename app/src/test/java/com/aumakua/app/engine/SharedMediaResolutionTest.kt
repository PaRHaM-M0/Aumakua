package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedMediaResolutionTest {
    @Test fun `story media id from phone URL matches server composite ID`() {
        assertTrue(LinkParser.sameMediaId("4051383904723512573_1428711664", "4051383904723512573"))
        assertTrue(LinkParser.sameMediaId("4051383904723512573", "4051383904723512573_1428711664"))
        assertFalse(LinkParser.sameMediaId("4051383904723512574_1428711664", "4051383904723512573"))
        assertFalse(LinkParser.sameMediaId(null, null))
        assertFalse(LinkParser.sameMediaId("", ""))
    }
    @Test fun `carousel cover with advertised missing children is not a complete post`() {
        val node = JSONObject("""{"id":"1","code":"DY13c0zgAM2","media_type":8,"carousel_media_count":6,
            "image_versions2":{"candidates":[{"url":"https://cdn.invalid/cover.jpg"}]}}""")
        val parser = EmbedResolver()
        assertNull(parser.postFromJson(JSONObject().put("data", node), "DY13c0zgAM2", LinkParser.Parsed.Post.Kind.P))
        node.put("carousel_media", org.json.JSONArray((1..6).map { index -> JSONObject().put("pk", index.toString()).put("media_type", 1)
            .put("image_versions2", JSONObject().put("candidates", org.json.JSONArray().put(JSONObject().put("url", "https://cdn.invalid/$index.jpg")))) }))
        val post = parser.postFromJson(JSONObject().put("data", node), "DY13c0zgAM2", LinkParser.Parsed.Post.Kind.P)!!
        assertEquals(6, post.items.size)
        assertEquals(5, LinkParser.initialItem("https://www.instagram.com/p/DY13c0zgAM2/?img_index=5&fqnt=tracking", post.items))
    }
}
