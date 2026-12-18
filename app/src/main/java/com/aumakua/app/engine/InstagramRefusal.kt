package com.aumakua.app.engine

import org.json.JSONObject
import java.util.Locale

/** Inspect only refusal fields, not captions or arbitrary serialized response content. */
object InstagramRefusal {
    fun isRateLimited(root: JSONObject): Boolean {
        val errors = root.optJSONArray("errors")
        if (errors != null && (0 until errors.length()).any { index ->
            val error = errors.optJSONObject(index)
            error?.optInt("code") == 1675004 || error?.optJSONObject("extensions")?.optInt("code") == 1675004
        }) return true
        if (root.optString("status") != "fail") return false
        val message = root.optString("message").lowercase(Locale.ROOT)
        return listOf("please wait a few minutes", "too many requests", "rate_limit", "rate limit")
            .any { it in message }
    }
}
