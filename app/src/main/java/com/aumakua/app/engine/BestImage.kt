package com.aumakua.app.engine

import org.json.JSONObject

/** Compare all returned candidates; never invent CDN URLs or upscale a thumbnail. */
object BestImage {
    /** Grid images use a served medium rendition; download selection stays full-resolution. */
    fun previewCandidates(node: JSONObject): List<String> {
        val choices = mutableListOf<Pair<Long, String>>()
        for (array in listOf(node.optJSONObject("image_versions2")?.optJSONArray("candidates"), node.optJSONArray("thumbnail_resources"), node.optJSONArray("display_resources"))) {
            if (array == null) continue
            for (i in 0 until array.length()) array.optJSONObject(i)?.let {
                val url = it.optString("url").ifBlank { it.optString("src") }
                val width = it.optLong("width", it.optLong("config_width"))
                if (url.startsWith("https://") && width > 0) choices += kotlin.math.abs(width - 480) to url
            }
        }
        return (choices.sortedBy { it.first }.map { it.second } + candidates(node)).distinct()
    }

    fun from(node: JSONObject): String? = candidates(node).firstOrNull()
    fun candidates(node: JSONObject): List<String> = candidates(node, 0)
    private fun candidates(node: JSONObject, depth: Int): List<String> {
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
        for (name in listOf("image", "thumbnail_image")) node.optJSONObject(name)?.let {
            add(it.optString("uri").ifBlank { it.optString("url") }.ifBlank { it.optString("src") }, it.optLong("width"), it.optLong("height"))
        }
        val dimensions = node.optJSONObject("dimensions")
        add(node.optString("display_url"), dimensions?.optLong("width") ?: 0, dimensions?.optLong("height") ?: 0)
        for (name in listOf("thumbnail_src", "thumbnail_url", "thumbnail")) {
            val raw = node.opt(name)
            val url = if (raw is JSONObject) raw.optString("url").ifBlank { raw.optString("src") } else raw?.toString().orEmpty()
            add(url, 0, 0)
        }
        val result = candidates.sortedByDescending { it.first }.map { it.second }.toMutableList()
        if (depth < 2) {
            node.optJSONArray("carousel_media")?.optJSONObject(0)?.let { result += candidates(it, depth + 1) }
            node.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")?.optJSONObject(0)?.optJSONObject("node")
                ?.let { result += candidates(it, depth + 1) }
        }
        return result.distinct()
    }
}
