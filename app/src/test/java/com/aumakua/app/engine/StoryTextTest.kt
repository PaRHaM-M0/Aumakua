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
    @Test fun `modern GraphQL bloks mentions and native question text are retained`() {
        val node = JSONObject("""{"story_bloks_stickers":[{"bloks_sticker":{"bloks_sticker_type":"mention","sticker_data":{"ig_mention":{"username":"sample"}}}}],"story_questions":[{"question_sticker":{"question":"Your favourite song?","viewer_can_interact":true}}],"story_polls":[{"poll_sticker":{"question":"Choose","tallies":[{"text":"A","count":200},{"text":"B","count":100}]}}]}""")
        assertEquals("@sample\n\nYour favourite song?\n\nChoose\n\nA\n\nB", StoryText.from(node))
    }
    @Test fun `native coauthor identities stay structured and deduplicate case insensitively`() {
        val node = JSONObject("""{"coauthor_producers":[{"username":"sample"},{"user":{"username":"collab.user"}},{"username":"SAMPLE"},{"username":"bad username"}]}""")
        assertEquals(listOf("sample", "collab.user"), StoryText.collaborators(node))
        assertNull(StoryText.from(node))
    }
    @Test fun `arbitrary labels and pixels do not become invented captions`() {
        assertNull(StoryText.from(JSONObject("""{"accessibility_caption":"A person standing","user":{"full_name":"Name"}}""")))
    }
}
