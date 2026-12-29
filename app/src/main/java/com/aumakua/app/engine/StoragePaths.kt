package com.aumakua.app.engine

/** A single safe owner segment. Never accept paths, dots-only segments or arbitrary URLs. */
object StoragePaths {
    fun owner(username: String?): String = username?.trim()?.removePrefix("@")
        ?.takeIf { it.matches(Regex("[A-Za-z0-9_.]{1,30}")) && it.any { c -> c != '.' } }
        ?.lowercase() ?: "_unknown_owner"

    /** Stable, path-safe content identity for a post/page directory. */
    fun pageId(value: String?): String = value?.trim()?.takeIf {
        it.matches(Regex("[A-Za-z0-9_-]{1,80}")) && it.any { c -> c != '.' }
    } ?: value?.takeIf { it.isNotBlank() }?.let {
        "id_" + java.security.MessageDigest.getInstance("SHA-256")
            .digest(it.toByteArray(Charsets.UTF_8)).take(6).joinToString("") { byte -> "%02x".format(byte) }
    } ?: "_unknown_page"

    fun relative(username: String?, pageId: String? = null): String =
        "Download/Aumakua/${owner(username)}/" + (pageId?.let { "${pageId(it)}/" } ?: "")
}
