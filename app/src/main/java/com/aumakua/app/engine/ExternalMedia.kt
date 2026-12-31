package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Provider-neutral semantic choices. CDN addresses/headers are not persisted in the queue. */
data class ExternalFormat(val id: String, val width: Int, val height: Int, val fps: Int,
                          val videoCodec: String, val audioCodec: String) {
    val edge: Int get() = if (width > 0 && height > 0) minOf(width, height) else maxOf(width, height)
}
data class ExternalImage(val url: String, val width: Int, val height: Int)
data class ExternalMedia(val id: String, val title: String, val owner: String, val thumbnail: String?,
                         val formats: List<ExternalFormat>, val hasAudio: Boolean,
                         val isVideo: Boolean = true, val directUrl: String? = null,
                         val directVariants: List<VideoVariant> = emptyList(), val caption: String? = null,
                         val sourceUrl: String? = null, val collectionName: String? = null,
                         val collectionOwner: String? = null, val collectionId: String? = null,
                         val embeddedUrl: String? = null, val embeddedId: String? = null,
                         val pinImageKey: String? = null, val unavailableSources: List<String> = emptyList(), val collectionExpected: Long? = null,
                         val rssPhoto: Boolean = false, val rssListed: Int = 0, val rssMissing: Int = 0,
                         val imageRenditions: List<ExternalImage> = emptyList(), val audio: SoundCloudAudio? = null,
                         val collectionSection: String? = null, val durationMs: Long? = null,
                         val collectionSectionCount: Int? = null, val collectionSectionPages: Int? = null,
                         val collectionSectionCursors: Int? = null, val collectionFeedPages: Int? = null,
                         val collectionFeedCursors: Int? = null,
                         /** Field-level provider paths for catalog metadata; never stores signed URLs. */
                         val metadataSources: Map<String, String> = emptyMap()) {
    fun resolutions(minimum: Int): List<Int> = formats.map { it.edge }.filter { it >= minimum }.distinct().sorted()
}

object ExternalMetadata {
    fun parse(root: JSONObject): List<ExternalMedia> {
        root.optJSONArray("entries")?.let { entries ->
            return (0 until entries.length()).flatMap { i ->
                entries.optJSONObject(i)?.let { parse(it) } ?: throw AppError.ExternalAccessBlocked("missing-media-entry")
            }
        }
        if (root.optBoolean("is_live") || root.optBoolean("has_drm"))
            throw AppError.ExternalAccessBlocked("live-or-protected-media")
        val formats = root.optJSONArray("formats")
        val all = if (formats != null) (0 until formats.length()).mapNotNull { formats.optJSONObject(it) }
            else listOf(root)
        val videos = all.filter { it.optString("vcodec") != "none" &&
            (it.optInt("width") > 0 || it.optInt("height") > 0 || it.optString("vcodec").isNotBlank()) }
        val parsed = videos.map { ExternalFormat(it.optString("format_id"), it.optInt("width"), it.optInt("height"),
            it.optDouble("fps", 0.0).toInt(), it.optString("vcodec"), it.optString("acodec")) }
        val id = root.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: throw AppError.NotFound
        val image = root.optString("ext").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif") && parsed.isEmpty()
        if (parsed.isEmpty() && !image) throw AppError.ExternalAccessBlocked("missing-video-formats")
        return listOf(ExternalMedia(id, root.optString("title").ifBlank { id },
            listOf("uploader_id", "channel", "uploader").map { root.optString(it).trim().removePrefix("@") }
                .firstOrNull { it.isNotBlank() && it != "null" && it != id && !it.all(Char::isDigit) }.orEmpty(),
            root.optString("thumbnail").takeIf { it.startsWith("https://") }, parsed,
            all.any { it.optString("acodec").let { codec -> codec.isNotBlank() && codec != "none" && codec != "null" } },
            isVideo = !image, directUrl = if (image) root.optString("url") else null,
            caption = root.optString("description").takeUnless { it.isBlank() || it == "null" }))
    }

    /** Exact available short-edge class. No synthetic upscale, cap or silent lower-quality fallback. */
    fun selector(edge: Int?, requireAudio: Boolean): String {
        require(edge == null || edge > 0)
        val audio = if (requireAudio) "[acodec!=none]" else ""
        if (edge == null) return if (requireAudio) "bv*+ba/b$audio" else "bv*+ba/bv*/b"
        val video = "bv*[width=$edge]+ba/bv*[height=$edge]+ba"
        return "$video/b[width=$edge]$audio/b[height=$edge]$audio" +
            if (!requireAudio) "/bv*[width=$edge]/bv*[height=$edge]" else ""
    }
}
