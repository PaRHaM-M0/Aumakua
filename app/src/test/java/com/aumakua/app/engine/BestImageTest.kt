package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BestImageTest {
    @Test fun `profile summary preserves every served candidate including child cover`() {
        val node = JSONObject("""{"image_versions2":{"candidates":[{"url":"https://cdn.invalid/large.jpg","width":1080,"height":1080},
            {"url":"https://cdn.invalid/small.jpg","width":320,"height":320}]},"thumbnail_src":"https://cdn.invalid/preview.jpg"}""")
        assertEquals(listOf("https://cdn.invalid/large.jpg", "https://cdn.invalid/small.jpg", "https://cdn.invalid/preview.jpg"), BestImage.candidates(node))
        assertEquals("https://cdn.invalid/child.jpg", BestImage.from(JSONObject("""{"edge_sidecar_to_children":{"edges":[{"node":{"display_url":"https://cdn.invalid/child.jpg"}}]}}""")))
    }
    @Test fun `object thumbnail is a served URL not JSONObject string`() {
        assertEquals("https://cdn.invalid/thumb.jpg", BestImage.from(JSONObject("""{"thumbnail":{"url":"https://cdn.invalid/thumb.jpg"}}""")))
    }
}
