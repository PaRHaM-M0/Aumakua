package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StoryTextTest {
    @Test fun `provider captions and text stickers are retained and deduplicated`() {
        val node = JSONObject("""{"caption":{"text":"Caption"},"story_text":[{"text":"Sticker"},{"text":"Caption"}]}""")
        assertEquals("Caption\n\nSticker", StoryText.from(node))
    }
    @Test fun `native mention and hashtag stickers are extracted without OCR`() {
        val node = JSONObject("""{"reel_mentions":[{"user":{"username":"sample"}}],"story_hashtags":[{"hashtag":{"name":"music"}}]}""")
        assertEquals("@sample\n\n#music", StoryText.from(node))
    }
    @Test fun `arbitrary labels and pixels do not become invented captions`() {
        assertNull(StoryText.from(JSONObject("""{"accessibility_caption":"A person standing","user":{"full_name":"Name"}}""")))
    }
}
