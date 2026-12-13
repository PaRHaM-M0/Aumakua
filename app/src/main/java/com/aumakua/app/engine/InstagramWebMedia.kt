package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Contracts of the current web app, shared by anonymous transport and regression tests. */
object InstagramWebMedia {
    data class HighlightPage(val nodes: List<JSONObject>, val next: String?)
    fun highlights(root: JSONObject, ownerId: String): HighlightPage {
        val connection = root.optJSONObject("data")?.optJSONObject("highlights")
            ?: throw AppError.PublicAccessBlocked("highlight-connection-missing")
        val edges = connection.optJSONArray("edges")
            ?: throw AppError.PublicAccessBlocked("highlight-edges-missing")
        val info = connection.optJSONObject("page_info")
            ?: throw AppError.PublicAccessBlocked("highlight-page-info-missing")
        val nodes = (0 until edges.length()).map { i ->
            val node = edges.optJSONObject(i)?.optJSONObject("node")
                ?: throw AppError.PublicAccessBlocked("highlight-node-missing")
            val id = node.optString("id").removePrefix("highlight:")
            if (!id.matches(Regex("[0-9]+"))) throw AppError.PublicAccessBlocked("highlight-id-invalid")
            val owner = node.optJSONObject("user")?.let(ProfileParser::identity)
            if (owner != ownerId) throw AppError.PublicAccessBlocked("highlight-owner-mismatch")
            node
        }
        val next = if (info.optBoolean("has_next_page")) info.optString("end_cursor")
            .takeIf { it.isNotBlank() && it != "null" }
            ?: throw AppError.PublicAccessBlocked("highlight-cursor-missing") else null
        return HighlightPage(nodes, next)
    }

    /** Shared URL owner hints are untrusted until matched against the served reel. */
    fun requireOwner(reel: JSONObject, expected: String) {
        val owner = reel.optJSONObject("user")?.let(ProfileParser::identity)
            ?: reel.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("user")?.let(ProfileParser::identity)
        if (owner != expected) throw AppError.PublicAccessBlocked("highlight-owner-mismatch")
    }

    fun reel(root: JSONObject, requested: String): JSONObject? {
        require(requested.matches(Regex("(?:highlight:)?[0-9]+")))
        val reels = root.optJSONObject("data")?.optJSONObject("xdt_api__v1__feed__reels_media")
            ?.optJSONArray("reels_media") ?: throw AppError.PublicAccessBlocked("web-reels-payload-missing")
        if (reels.length() == 0) return null
        val candidates = (0 until reels.length()).mapNotNull { reels.optJSONObject(it) }
        val reel = candidates.firstOrNull { node ->
            val id = node.optString("id")
            if (requested.startsWith("highlight:")) id == requested || id == requested.removePrefix("highlight:")
            else id == requested || node.optJSONObject("user")?.let(ProfileParser::identity) == requested
        } ?: throw AppError.PublicAccessBlocked("web-reel-identity-mismatch")
        if (reel.optJSONArray("items") == null) throw AppError.PublicAccessBlocked("web-reel-items-missing")
        return reel
    }
}
