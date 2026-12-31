package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Continuation validation shared by feeds and saved collections. Never truncate silently. */
object InstagramPagination {
    fun next(json: JSONObject, seen: MutableSet<String>): String {
        val cursor = json.optString("next_max_id").ifBlank { json.optString("max_id") }
            .takeIf { it.isNotBlank() && it != "null" }
            ?: throw AppError.Unknown("Missing pagination cursor")
        if (!seen.add(cursor)) throw AppError.Unknown("Repeated pagination cursor")
        return cursor
    }
}
