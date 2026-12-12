package com.aumakua.app.engine

/** A single safe owner segment. Never accept paths, dots-only segments or arbitrary URLs. */
object StoragePaths {
    fun owner(username: String?): String = username?.trim()?.removePrefix("@")
        ?.takeIf { it.matches(Regex("[A-Za-z0-9_.]{1,30}")) && it.any { c -> c != '.' } }
        ?.lowercase() ?: "_unknown_owner"

    fun relative(username: String?): String = "Download/Aumakua/${owner(username)}/"
}
