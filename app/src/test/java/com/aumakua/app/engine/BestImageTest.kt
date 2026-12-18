package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BestImageTest {
    @Test fun `grid selects medium served rendition while full download stays high resolution`() {
        val node = org.json.JSONObject("""{"display_resources":[{"src":"https://cdn.example/small.jpg","config_width":150,"config_height":150},{"src":"https://cdn.example/grid.jpg","config_width":480,"config_height":480},{"src":"https://cdn.example/full.jpg","config_width":1440,"config_height":1440}]}""")
        assertEquals("https://cdn.example/grid.jpg", BestImage.previewCandidates(node).first())
        assertEquals("https://cdn.example/full.jpg", BestImage.from(node))
        assertEquals("https://cdn.example/relay.jpg", BestImage.from(org.json.JSONObject("""{"image":{"uri":"https://cdn.example/relay.jpg","width":640,"height":640}}""")))
    }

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
