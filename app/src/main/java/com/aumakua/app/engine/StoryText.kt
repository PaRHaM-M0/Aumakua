package com.aumakua.app.engine

import org.json.JSONObject

/** Extract actual caption/text stickers only, not arbitrary JSON, alt text or OCR guesses. */
object StoryText {
    fun from(node: JSONObject): String? {
        val text = linkedSetOf<String>()
        fun add(value: String?) { value?.trim()?.takeIf { it.isNotBlank() && it != "null" }?.let { text.add(it) } }
        val caption = node.opt("caption")
        if (caption is String) add(caption)
        if (caption is JSONObject) add(caption.optString("text"))
        for (key in listOf("story_text", "text_stickers")) {
            val stickers = node.optJSONArray(key) ?: continue
            for (index in 0 until stickers.length()) {
                val sticker = stickers.optJSONObject(index) ?: continue
                add(sticker.optString("text"))
                add(sticker.optJSONObject("text_sticker")?.optString("text"))
            }
        }
        return text.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }
}
