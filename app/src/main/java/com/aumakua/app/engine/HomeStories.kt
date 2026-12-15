package com.aumakua.app.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Home-only cache, separate from Monitor. Successful refresh time survives process death. */
class HomeStories(context: Context, private val clock: () -> Long = { System.currentTimeMillis() }) {
    private val prefs = context.getSharedPreferences("home_story_cache", Context.MODE_PRIVATE)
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
        (clock() - attemptedAt >= 60_000L && (clock() < refreshedAt || clock() - refreshedAt >= if (entry) 900_000L else 3_600_000L))
    @Synchronized fun refresh(id: String, api: SessionApi, force: Boolean = false): List<InstagramDiscovery.Reel> {
        val due = due(id)
        entry = false
        if (!force && !due) return cached(id)
        attemptedAt = clock()
        val next = api.followingStoryTray()
        reels = next; account = id; refreshedAt = clock()
        val tray = JSONArray(next.map { reel -> JSONObject().put("latest_reel_media", reel.latestAt).put("user",
            JSONObject().put("pk", reel.user.id).put("username", reel.user.username).put("full_name", reel.user.name)
                .putOpt("profile_pic_url", reel.user.avatar).putOpt("follower_count", reel.user.followers)) })
        prefs.edit().putString("account", id).putLong("refreshedAt", refreshedAt).putString("tray", JSONObject().put("tray", tray).toString()).apply()
        return next
    }
}
