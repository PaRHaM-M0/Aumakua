package com.aumakua.app.engine

import java.net.URI

/** Read-only metadata parsing. Never executes downloaded JavaScript or follows arbitrary URLs. */
object InstagramOperations {
    private val names = setOf("PolarisSearchBoxRefetchableQuery", "PolarisProfilePageContentQuery", "PolarisStoriesV3ReelPageStandaloneQuery",
        "ProfileStoryHighlightsTrayContentQuery_connection", "PolarisProfilePostsTabContentQuery_connection",
        "PolarisLoggedOutDesktopWWWProfilePostsTabContentQuery_connection")

    /** Bounded Metro operation modules, as used by the web app. Unknown modules are ignored. */
    fun ids(script: String): Map<String, String> = buildMap {
        for (name in names) {
            val module = Regex("""__d\(\s*["']${Regex.escape(name)}_instagramRelayOperation["']\s*,\s*\[\s*]\s*,([^;]{1,600})""")
                .find(script)?.groupValues?.get(1) ?: continue
            val id = Regex("""\.exports\s*=\s*["']([0-9]{5,30})["']""").find(module)?.groupValues?.get(1) ?: continue
            put(name, id)
        }
    }

    /** Only public static bundles explicitly linked by the current Instagram HTML page. */
    fun bundles(html: String): List<String> = Regex("""<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        .findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.filter { value ->
            runCatching {
                val uri = URI(value)
                uri.scheme == "https" && uri.host == "static.cdninstagram.com" && uri.userInfo == null && uri.port == -1 &&
                    uri.path.startsWith("/rsrc.php/") && uri.path.endsWith(".js")
            }.getOrDefault(false)
        }.distinct().take(4).toList()
}
