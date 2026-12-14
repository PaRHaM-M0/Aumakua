package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer

/** Same account/access boundaries as interactive download. Profile URLs mean avatar only. */
object BatchResolver {
    fun resolve(container: AppContainer, url: String): List<PostInfo> = when (val parsed = LinkParser.parse(url)) {
        is LinkParser.Parsed.Post -> listOf(try { container.embed.resolve(parsed.code, parsed.kind).post }
            catch (e: AppError) {
                if (container.session.isLoggedIn() && e !is AppError.RateLimited)
                    container.sessionApi.postByCode(parsed.code, parsed.kind) else throw e
            })
        is LinkParser.Parsed.Profile -> listOf(container.sessionApi.avatarMedia(container.sessionApi.profileByUsername(parsed.username)))
        is LinkParser.Parsed.Highlight -> container.sessionApi.highlightMedia(parsed.highlightId, parsed.ownerId).ifEmpty { throw AppError.NotFound }
        is LinkParser.Parsed.Story -> {
            val allStories = if (parsed.mediaId != null)
                listOf(container.sessionApi.exactStory(parsed.username, parsed.mediaId))
                else container.sessionApi.activeStories(parsed.username)
            val media = allStories.filter { when {
                    parsed.providerKey != null -> it.providerKey == parsed.providerKey
                    parsed.mediaId != null -> LinkParser.sameMediaId(it.mediaId, parsed.mediaId)
                    else -> true
                } }
            if (media.isEmpty()) {
                if (parsed.mediaId != null && allStories.any { it.providerKey != null })
                    throw AppError.PublicAccessBlocked("anonymous-original-story-id-unavailable")
                throw AppError.ExpiredStory
            }
            media.map { container.sessionApi.storyAsPost(parsed.username, it) }
        }
        is LinkParser.Parsed.Share -> {
            val target = Http.get("https://www.instagram.com/share/${parsed.token}/",
                mapOf("User-Agent" to Http.WEB_USER_AGENT)).use { it.request.url.toString() }
            if (LinkParser.parse(target) !is LinkParser.Parsed.Post) throw AppError.InvalidLink(url)
            resolve(container, target)
        }
        is LinkParser.Parsed.Invalid -> throw AppError.InvalidLink(url)
    }
}
