package com.aumakua.app.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Home-only cache, separate from Monitor. Successful refresh time survives process death. */
class HomeStories(context: Context, private val clock: () -> Long = { System.currentTimeMillis() }, preferenceName: String = "home_story_cache") {
    private val prefs = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
    private var account: String? = prefs.getString("account", null)
    private var refreshedAt = prefs.getLong("refreshedAt", 0)
    private var attemptedAt = 0L
    private var entry = true
    private var reels = runCatching {
        InstagramDiscovery.tray(JSONObject(prefs.getString("tray", "{\"tray\":[]}")!!))
    }.getOrDefault(emptyList())
    @Synchronized fun onEntry() { entry = true }
    @Synchronized fun cached(id: String?): List<InstagramDiscovery.Reel> = if (id == account) reels else emptyList()
    @Synchronized fun due(id: String?, entry: Boolean = this.entry): Boolean = id != account ||
        (clock() - attemptedAt >= 60_000L && (clock() < refreshedAt || clock() - refreshedAt >= if (entry) 3_600_000L else 14_400_000L))
    private val manualRequests = java.util.ArrayDeque<Long>()
    private val refreshLock = Any()
    fun refresh(id: String, api: SessionApi, force: Boolean = false): List<InstagramDiscovery.Reel> = synchronized(refreshLock) {
        // Never hold the state monitor across browser/network IO. Activity.onStart
        // reads this state on Main, while the browser also needs Main to finish.
        val needed = synchronized(this) {
            val now = clock()
            while (manualRequests.isNotEmpty() && now - manualRequests.first >= 60_000L) manualRequests.removeFirst()
            if (force && manualRequests.size >= 3) throw com.aumakua.app.core.AppError.RateLimited
            val needed = force || due(id)
            if (force && needed) manualRequests.addLast(now)
            entry = false
            if (needed) attemptedAt = clock()
            needed
        }
        if (!needed) return@synchronized cached(id)
        val next = api.followingStoryTray()
        synchronized(this) {
            reels = next; account = id; refreshedAt = clock()
            val tray = JSONArray(next.map { reel -> JSONObject().put("latest_reel_media", reel.latestAt).put("user",
                JSONObject().put("pk", reel.user.id).put("username", reel.user.username).put("full_name", reel.user.name)
                    .putOpt("profile_pic_url", reel.user.avatar).putOpt("follower_count", reel.user.followers)) })
            prefs.edit().putString("account", id).putLong("refreshedAt", refreshedAt).putString("tray", JSONObject().put("tray", tray).toString()).apply()
        }
        next
    }
}
