package com.aumakua.app.engine

/** Process-wide Home-only cache. Tab changes never reset the successful refresh clock. */
class HomeStories(private val clock: () -> Long = { System.currentTimeMillis() }) {
    private var account: String? = null
    private var refreshedAt = 0L
    private var attemptedAt = 0L
    private var reels = emptyList<InstagramDiscovery.Reel>()
    @Synchronized fun cached(id: String?): List<InstagramDiscovery.Reel> = if (id == account) reels else emptyList()
    @Synchronized fun due(id: String?, entry: Boolean): Boolean = id != account ||
        (clock() - attemptedAt >= 60_000L && clock() - refreshedAt >= if (entry) 900_000L else 3_600_000L)
    @Synchronized fun refresh(id: String, api: SessionApi, force: Boolean = false, entry: Boolean = false): List<InstagramDiscovery.Reel> {
        if (!force && !due(id, entry)) return cached(id)
        attemptedAt = clock()
        val next = api.followingStoryTray()
        reels = next; account = id; refreshedAt = clock()
        return next
    }
}
