package com.aumakua.app.engine

import org.json.JSONObject

/** Extract actual caption/text stickers only, not arbitrary JSON, alt text or OCR guesses. */
object StoryText {
    /** Native coauthor identities stay structured when present; they are not folded into caption text. */
    fun collaborators(node: JSONObject): List<String> {
        val producers = node.optJSONArray("coauthor_producers") ?: return emptyList()
        return (0 until producers.length()).mapNotNull { index ->
            val producer = producers.optJSONObject(index) ?: return@mapNotNull null
            val user = producer.optJSONObject("user") ?: producer.optJSONObject("profile") ?: producer
            LinkParser.looksLikeUsername(user.optString("username"))
        }.distinctBy { it.lowercase(java.util.Locale.ROOT) }
    }

    fun from(node: JSONObject): String? {
        val text = linkedSetOf<String>()
        fun add(value: String?) { value?.trim()?.takeIf { it.isNotBlank() && it != "null" }?.let { text.add(it) } }
        val caption = node.opt("caption")
        if (caption is String) add(caption)
        if (caption is JSONObject) add(caption.optString("text"))
        for (key in listOf("story_text", "text_stickers", "story_text_stickers")) {
            val stickers = node.optJSONArray(key) ?: continue
            for (index in 0 until stickers.length()) {
                val sticker = stickers.optJSONObject(index) ?: continue
                add(sticker.optString("text"))
                add(sticker.optJSONObject("text_sticker")?.optString("text"))
            }
        }
        // Reviewed instagrapi extract_story_v1: reel_mentions[].user and
        // story_hashtags[].hashtag are distinct from caption/text stickers.
        for ((key, child, field, prefix) in listOf(
            listOf("reel_mentions", "user", "username", "@"),
            listOf("story_mentions", "user", "username", "@"),
            listOf("story_hashtags", "hashtag", "name", "#"),
        )) {
            val entries = node.optJSONArray(key) ?: continue
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: continue
                val value = entry.optJSONObject(child)?.optString(field)?.trim().orEmpty()
                if (value.isNotEmpty() && value != "null") add(prefix + value.removePrefix(prefix))
            }
        }
        // Modern web/GraphQL mentions: reviewed gallery-dl _extract_tagged_users
        // and ig-helper storyTaggedProfiles; do not recursively scrape unrelated user data.
        node.optJSONArray("story_bloks_stickers")?.let { stickers ->
            for (index in 0 until stickers.length()) {
                val sticker = stickers.optJSONObject(index)?.optJSONObject("bloks_sticker") ?: continue
                if (sticker.optString("bloks_sticker_type") == "mention") {
                    val username = sticker.optJSONObject("sticker_data")?.optJSONObject("ig_mention")?.optString("username")
                    if (!username.isNullOrBlank() && username != "null") add("@" + username.removePrefix("@"))
                }
            }
        }
        // Native question/poll/quiz/countdown text, verified against a reels_media
        // response fixture. Include visible options, never vote counts or viewer answers.
        for ((array, child) in listOf("story_questions" to "question_sticker", "story_polls" to "poll_sticker",
            "story_quizs" to "quiz_sticker", "story_countdowns" to "countdown_sticker")) {
            val stickers = node.optJSONArray(array) ?: continue
            for (index in 0 until stickers.length()) {
                val sticker = stickers.optJSONObject(index)?.optJSONObject(child) ?: continue
                add(sticker.optString("question")); add(sticker.optString("text"))
                sticker.optJSONArray("tallies")?.let { options ->
                    for (option in 0 until options.length()) add(options.optJSONObject(option)?.optString("text"))
                }
            }
        }
        return text.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }
}
