package com.aumakua.app.engine

/** Inspect upstream text in memory only; return an allowlisted code, never URLs/tokens/logs. */
object ExternalFailure {
    fun classify(message: String?): String {
        val text = message.orEmpty().lowercase(java.util.Locale.ROOT)
        val httpStatus = Regex("(?:http error|http status|status code)\\s*[:=]?\\s*(401|403|404|410)\\b")
            .find(text)?.groupValues?.get(1)
        return when {
            "po token" in text || "po_token" in text -> "youtube-token"
            "sign in to confirm" in text || "not a bot" in text -> "youtube-verification"
            "javascript" in text || "challenge solving" in text || "js runtime" in text || "nsig" in text -> "youtube-js"
            "requested format is not available" in text -> "format-unavailable"
            ("track is not available for download" in text || "not downloadable" in text) -> "soundcloud-download-disabled"
            "unsupported url" in text -> "unsupported-url"
            "429" in text || "too many requests" in text -> "rate-limit"
            httpStatus != null -> "external-http-$httpStatus"
            "timed out" in text || "unable to download" in text || "network is unreachable" in text -> "connection"
            else -> "external-extractor-or-access"
        }
    }
}
