package com.aumakua.app.engine

import org.json.JSONObject

/** Compare all returned candidates; never invent CDN URLs or upscale a thumbnail. */
object BestImage {
    fun from(node: JSONObject): String? = from(node, 0)
    private fun from(node: JSONObject, depth: Int): String? {
        val candidates = mutableListOf<Pair<Long, String>>()
        fun add(url: String, width: Long, height: Long) {
            if (url.startsWith("https://")) candidates += width.coerceIn(0, 100_000) * height.coerceIn(0, 100_000) to url
        }
        for (array in listOf(node.optJSONObject("image_versions2")?.optJSONArray("candidates"), node.optJSONArray("display_resources"))) {
            if (array == null) continue
            for (i in 0 until array.length()) array.optJSONObject(i)?.let {
                add(it.optString("url").ifBlank { it.optString("src") },
                    it.optLong("width", it.optLong("config_width")), it.optLong("height", it.optLong("config_height")))
            }
        }
        val dimensions = node.optJSONObject("dimensions")
        add(node.optString("display_url"), dimensions?.optLong("width") ?: 0, dimensions?.optLong("height") ?: 0)
        return candidates.maxByOrNull { it.first }?.second
            ?: node.optString("thumbnail_src").takeIf { it.startsWith("https://") }
            ?: node.optString("thumbnail_url").takeIf { it.startsWith("https://") }
            ?: if (depth < 2) node.optJSONArray("carousel_media")?.optJSONObject(0)?.let { from(it, depth + 1) } else null
    }
}
