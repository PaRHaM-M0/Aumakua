package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Source quality, never a request to re-encode a low quality stream as 320. */
data class SoundCloudFormat(val id: String, val kbps: Int?, val original: Boolean, val lossless: Boolean)
data class SoundCloudAudio(val formats: List<SoundCloudFormat>, val artist: String, val album: String?,
    val lyrics: String?, val artworkOriginal: Boolean, val lyricsInferred: Boolean = false) {
    fun select(kbps: Int?): SoundCloudFormat {
        val available = formats.filter { kbps == null || it.kbps == kbps }
        return available.firstOrNull { it.original && it.lossless }
            ?: available.filter { it.original && (it.kbps ?: 0) >= MIN_SOURCE_KBPS }
                .maxByOrNull { it.kbps ?: 0 }
            ?: available.filter { (it.kbps ?: 0) >= MIN_SOURCE_KBPS }
                .maxByOrNull { it.kbps ?: 0 }
            ?: throw AppError.ExternalAccessBlocked("soundcloud-source-quality-unavailable")
    }

    companion object {
        const val MIN_SOURCE_KBPS = 128
        // Only an explicitly marked lyrics block is eligible for automatic embedding.
        // Prose in Behind the track / Info is not itself proof of lyrics.
        const val LYRICS_PATTERN = "(?is)(?:^|\\n)\\s*(?:lyrics|متن آهنگ)\\s*[:：]\\s*(?P<meta_lyrics>.+?)(?=\\n\\s*(?:https?://|credits\\s*:|follow\\s*:)|\\Z)"
        fun explicitLyrics(description: String): String? = Regex(
            "(?is)(?:^|\\n)\\s*(?:lyrics|متن آهنگ)\\s*[:：]\\s*(.+?)(?=\\n\\s*(?:https?://|credits\\s*:|follow\\s*:)|$)"
        ).find(description)?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 10 }

        fun parse(root: JSONObject): ExternalMedia {
            if (root.optBoolean("has_drm") || root.optBoolean("is_live"))
                throw AppError.ExternalAccessBlocked("live-or-protected-media")
            val id = root.optString("id").takeIf { it.matches(Regex("[0-9]+")) } ?: throw AppError.NotFound
            val list = root.optJSONArray("formats") ?: throw AppError.ExternalAccessBlocked("soundcloud-formats-missing")
            var highestAdvertisedAbr = 0
            var advertisedOriginals = 0
            var excludedPreviews = 0
            val formats = (0 until list.length()).mapNotNull { index ->
                val node = list.optJSONObject(index) ?: return@mapNotNull null
                val formatId = node.optString("format_id")
                if (!formatId.matches(Regex("[A-Za-z0-9_.-]+")) || node.optBoolean("has_drm")) return@mapNotNull null
                val original = formatId == "download"
                val preview = formatId.contains("preview", true) || node.optInt("preference") < -1 ||
                    node.optString("url").contains("/preview/")
                if (preview) { excludedPreviews++; return@mapNotNull null }
                val bitrate = node.optDouble("abr", 0.0).takeIf { it.isFinite() && it > 0 }?.toInt()
                if (bitrate != null) highestAdvertisedAbr = maxOf(highestAdvertisedAbr, bitrate)
                if (original) advertisedOriginals++
                val lossless = original && node.optString("ext") in setOf("flac", "wav", "aiff", "aif")
                if (!original && (bitrate ?: 0) < MIN_SOURCE_KBPS) return@mapNotNull null
                if (original && !lossless && bitrate != null && bitrate < MIN_SOURCE_KBPS) return@mapNotNull null
                SoundCloudFormat(formatId, bitrate, original, lossless)
            }
            if (formats.isEmpty()) throw AppError.ExternalAccessBlocked(
                "soundcloud-source-quality-unavailable:formats=${list.length()}:max_abr=$highestAdvertisedAbr:" +
                    "originals=$advertisedOriginals:previews=$excludedPreviews")
            val description = root.optString("description").takeUnless { it == "null" }.orEmpty()
            val thumbnails = root.optJSONArray("thumbnails")
            val original = thumbnails?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                .lastOrNull { it.optString("id") == "original" && it.optString("url").startsWith("https://") } }
            fun field(name: String) = root.optString(name).takeUnless { it.isBlank() || it == "null" }
            val artist = field("artist") ?: field("uploader") ?: ""
            val artwork = original?.optString("url") ?: field("thumbnail")?.takeIf { it.startsWith("https://") }
            val explicit = explicitLyrics(description)
            val candidate = explicit ?: LyricsCandidate.from(description)
            return ExternalMedia(id, field("track") ?: field("title") ?: id, field("uploader_id") ?: artist,
                artwork, emptyList(), hasAudio = true, isVideo = false, caption = description,
                audio = SoundCloudAudio(formats, artist, field("album"), candidate, original != null, explicit == null && candidate != null),
                durationMs = root.optDouble("duration", -1.0).takeIf { it.isFinite() && it > 0 }
                    ?.times(1000.0)?.toLong())
        }
    }
}
