package com.aumakua.app.engine

import com.aumakua.app.core.AppError

/** Alternate public transports only on corrupt/foreign provider metadata, never on
 * privacy, authentication, rate-limit or HTTP refusals. Neither receives account cookies. */
class PublicCollectionRouter(
    private val primary: StoryNavigation = StoryNavigation(),
    private val alternate: PublicCollections = PublicCollections(),
) {
    private fun <T> resolve(first: () -> T, second: () -> T): T = try { first() }
        catch (error: AppError.PublicAccessBlocked) {
            if (error.stage !in setOf("storynav-owner", "storynav-lazy-profile-owner",
                    "storynav-profile-format", "storynav-profile-unavailable", "storynav-stories-format",
                    "storynav-stories-payload", "storynav-story-identity", "storynav-tray-owner", "storynav-tray-format")) throw error
            second()
        }
    fun stories(username: String) = resolve({ primary.stories(username) }, { alternate.stories(username) })
    fun story(username: String, id: String) = resolve({ primary.story(username, id) }, { alternate.story(username, id) })
    fun highlights(username: String) = resolve({ primary.highlights(username) }, { alternate.highlights(username) })
    fun highlightForUser(username: String, id: String) = resolve({ primary.highlightForUser(username, id) }, { alternate.highlight(username, id) })
}
