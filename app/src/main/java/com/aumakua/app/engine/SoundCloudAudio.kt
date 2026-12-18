package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Source quality, never a request to re-encode a low quality stream as 320. */
data class SoundCloudFormat(
    val id: String,
    val kbps: Int?,
    val original: Boolean,
    val lossless: Boolean,
    /** Size/duration estimate used only to decide whether an original merits a measured probe. */
    val estimatedKbps: Int? = null,
    /** Minimum output bitrate to verify after transfer; never inferred from the estimate alone. */
    val minimumOutputKbps: Int? = null,
) {
    val selectionKbps: Int? get() = kbps ?: estimatedKbps
}
data class SoundCloudAudio(val formats: List<SoundCloudFormat>, val artist: String, val album: String?,
    val lyrics: String?, val artworkOriginal: Boolean, val lyricsInferred: Boolean = false) {
    /**
     * Automatic choice is deliberately tiered: an original lossless source wins,
     * then 320 kbps (or better), then at least 256 kbps. Lower sources are never
     * selected implicitly; callers must use [selectExplicitLowerTier] after the
     * user has accepted the exact lower bitrate.
     *
     * A requested bitrate is an explicit choice and must match an advertised
     * format exactly. A failed preferred transfer is not permission to downgrade.
     */
    fun select(kbps: Int? = null): SoundCloudFormat {
        if (kbps != null) return formats.filter { it.kbps == kbps }
            .maxByOrNull { it.kbps ?: 0 }
            ?.copy(minimumOutputKbps = kbps)
            ?: throw AppError.ExternalAccessBlocked("soundcloud-requested-quality-unavailable")

        val losslessOriginal = formats.filter { it.original && it.lossless }
            .maxByOrNull { it.kbps ?: Int.MAX_VALUE }
        if (losslessOriginal != null) return losslessOriginal

        val preferred = formats.filter { (it.selectionKbps ?: 0) >= PREFERRED_SOURCE_KBPS }
            .maxByOrNull { it.selectionKbps ?: 0 }
        if (preferred != null) return preferred.copy(minimumOutputKbps =
            if (preferred.original && preferred.kbps == null) PREFERRED_SOURCE_KBPS else preferred.kbps)

        val fallback = formats.filter { (it.selectionKbps ?: 0) >= AUTOMATIC_FALLBACK_KBPS }
            .maxByOrNull { it.selectionKbps ?: 0 }
            ?: throw AppError.ExternalAccessBlocked("soundcloud-source-quality-unavailable:required=lossless-or-320-or-256")
        return fallback.copy(minimumOutputKbps =
            if (fallback.original && fallback.kbps == null) AUTOMATIC_FALLBACK_KBPS else fallback.kbps)
    }

    /** Best advertised 128–255 kbps source, to be used only after explicit user consent. */
    fun selectExplicitLowerTier(): SoundCloudFormat? = formats
        .filter { format -> format.kbps?.let { it in EXPLICIT_LOWER_TIER_KBPS until AUTOMATIC_FALLBACK_KBPS } == true }
        .maxByOrNull { it.kbps ?: 0 }

    companion object {
        const val MIN_SOURCE_KBPS = 128
        const val PREFERRED_SOURCE_KBPS = 320
        const val AUTOMATIC_FALLBACK_KBPS = 256
        const val EXPLICIT_LOWER_TIER_KBPS = 128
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
                val durationMs = root.optDouble("duration", -1.0).takeIf { it.isFinite() && it > 0 }?.times(1000.0)
                val fileSize = node.optLong("filesize", -1L).takeIf { it > 0L }
                // yt-dlp's SoundCloud original-download format intentionally has no ABR.
                // Estimate only from uploader-provided content length and full-track duration;
                // the downloaded bytes must independently pass an actual bitrate check.
                val estimatedKbps = if (original && bitrate == null && durationMs != null && fileSize != null)
                    (fileSize.toDouble() * 8.0 / durationMs).toInt().takeIf { it > 0 }
                else null
                if (!original && (bitrate ?: 0) < MIN_SOURCE_KBPS) return@mapNotNull null
                if (original && !lossless && bitrate != null && bitrate < MIN_SOURCE_KBPS) return@mapNotNull null
                SoundCloudFormat(formatId, bitrate, original, lossless, estimatedKbps)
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
