package com.aumakua.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.aumakua.app.AumakuaApp
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.core.LocaleHelper
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.data.db.MonitoredPageEntity
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.PostType
import org.json.JSONArray

/**
 * Checks monitored pages for new posts, stories and highlights.
 *
 * - First successful check only records a baseline (no notifications).
 * - Later checks report only content newer than the baseline / previous run.
 * - Behavior NOTIFY → notifications (per settings toggles).
 * - Behavior AUTODOWNLOAD → enqueues real downloads (deduped via archive).
 */
class MonitorWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    private val container get() = (applicationContext as AumakuaApp).container

    override suspend fun doWork(): Result {
        val settings = container.settings
        val localeCtx = LocaleHelper.wrap(applicationContext, settings.language)
        val pageId = inputData.getLong(KEY_PAGE_ID, -1L)
        val behaviorOverride = inputData.getString(KEY_BEHAVIOR)
        val trigger = inputData.getString(KEY_TRIGGER) ?: TRIGGER_MANUAL

        if (!container.session.isLoggedIn()) {
            // Surface the problem once; pages keep their lastError.
            NotificationHelper.notify(
                localeCtx,
                NotificationHelper.CHANNEL_ERRORS,
                NOTIF_SESSION,
                localeCtx.getString(R.string.notif_session_expired_title),
                localeCtx.getString(R.string.notif_session_expired_text),
                route = "settings",
            )
            return Result.success()
        }

        val pages = if (pageId > 0) {
            listOfNotNull(container.monitorRepo.getById(pageId))
        } else {
            container.monitorRepo.getActive()
        }
        if (pages.isEmpty()) return Result.success()

        var anyFailure = false
        for (page in pages) {
            if (isStopped) break
            try {
                checkPage(page, behaviorOverride, settings, localeCtx)
            } catch (e: AppError) {
                anyFailure = true
                container.monitorRepo.updateCheckResult(
                    id = page.id,
                    at = System.currentTimeMillis(),
                    newCount = page.lastNewCount,
                    errorKey = e.messageKey,
                    baselineMediaId = null,
                    storyIds = page.baselineStoryIds,
                    highlightIds = page.baselineHighlightIds,
                )
                // Account-wide refusal: do not continue polling every monitored profile.
                if (e is AppError.RateLimited || e is AppError.Challenge || e is AppError.LoginRequired) break
            } catch (t: Throwable) {
                anyFailure = true
                container.monitorRepo.updateCheckResult(
                    id = page.id,
                    at = System.currentTimeMillis(),
                    newCount = page.lastNewCount,
                    errorKey = AppError.fromThrowable(t).messageKey,
                    baselineMediaId = null,
                    storyIds = page.baselineStoryIds,
                    highlightIds = page.baselineHighlightIds,
                )
            }
        }
        if (anyFailure && trigger != TRIGGER_MANUAL) {
            NotificationHelper.notify(
                localeCtx,
                NotificationHelper.CHANNEL_ERRORS,
                NOTIF_MONITOR_FAIL,
                localeCtx.getString(R.string.notif_monitor_failed_title),
                pages.firstOrNull()?.let { p ->
                    localeCtx.getString(R.string.monitor_last_error, p.username)
                } ?: localeCtx.getString(R.string.error_generic),
                route = "monitor",
            )
        }
        return Result.success()
    }

    private suspend fun checkPage(
        page: MonitoredPageEntity,
        behaviorOverride: String?,
        settings: SettingsRepository,
        localeCtx: Context,
    ) {
        val api = container.sessionApi
        val now = System.currentTimeMillis()

        val options = com.aumakua.app.engine.WatchOptions.selected(page.watchOptions)
        // Stable numeric identity survives username changes.
        val profile = page.instagramId?.let { api.profileById(it) } ?: api.profileByUsername(page.username)
        val snapshot = org.json.JSONObject(com.aumakua.app.engine.WatchOptions.snapshot(profile)).apply {
            if ("notes" in options) put("notes", api.visibleNoteSnapshot(profile.id))
        }.toString()
        val profileChanges = com.aumakua.app.engine.WatchOptions.changes(page.profileSnapshot, snapshot, page.watchOptions)
        val posts = if ("posts" in options) api.monitorPosts(profile, page.baselineMediaId, page.profileSnapshot == null) else emptyList()
        // Do not turn an endpoint error into an empty successful baseline.
        val stories = if ("stories" in options) api.activeStories(profile.username) else emptyList()
        val highlights = if ("highlights" in options) api.highlights(profile.username) else emptyList()
        val highlightState = org.json.JSONObject()
        for (highlight in highlights) {
            val media = api.highlightMedia(highlight.id)
            highlightState.put(highlight.id, org.json.JSONObject().apply {
                put("title", highlight.title)
                put("cover", highlight.coverUrl?.substringBefore('?'))
                put("media", media.mapNotNull { it.mediaId ?: it.shortcode }.sorted().joinToString(","))
            }.toString())
        }
        val previousHighlights = org.json.JSONObject(page.highlightSnapshot ?: "{}")
        val removedHighlights = if (page.highlightSnapshot == null) 0 else
            previousHighlights.keys().asSequence().count { !highlightState.has(it) && "highlights" in options }
        val isNewPage = page.profileSnapshot == null

        // ---- new posts ----
        val newPosts: List<PostInfo> = if (isNewPage) {
            emptyList()
        } else {
            val baseline = page.baselineMediaId
            val idx = posts.indexOfFirst { it.mediaId == baseline || it.shortcode == baseline }
            val candidates = if (idx >= 0) posts.take(idx) else {
                // Baseline post fell out of the recent window: use time filter.
                val since = (page.lastCheckedAt ?: page.addedAt) / 1000
                posts.filter { (it.takenAt ?: 0) > since }
            }
            candidates.filter { p ->
                val id = p.mediaId ?: p.shortcode ?: return@filter false
                runCatching { container.db.archiveDao().getById(id) }.getOrNull() == null
            }
        }

        // ---- new stories ----
        val oldStoryIds = parseIdSet(page.baselineStoryIds)
        val newStories = if (isNewPage) emptyList() else
            stories.filter { it.mediaId !in oldStoryIds }

        // ---- new highlights ----
        val oldHighlightIds = parseIdSet(page.baselineHighlightIds)
        val newHighlights = if (isNewPage) emptyList() else
            highlights.filter { it.id !in oldHighlightIds || (page.highlightSnapshot != null &&
                previousHighlights.optString(it.id) != highlightState.optString(it.id)) }

        // ---- baseline bookkeeping ----
        val newBaselineMediaId = if (isNewPage) {
            posts.firstOrNull()?.mediaId ?: posts.firstOrNull()?.shortcode
        } else {
            posts.firstOrNull()?.mediaId ?: posts.firstOrNull()?.shortcode
        }
        val storyIdSet = (oldStoryIds + stories.map { it.mediaId }).toList().takeLast(200)
        val highlightIdSet = (oldHighlightIds + highlights.map { it.id }).toList()

        val behavior = behaviorOverride ?: page.behavior
        val newCount = newPosts.size + newStories.size + newHighlights.size + profileChanges.size + removedHighlights
        if (!isNewPage && profileChanges.isNotEmpty()) {
            NotificationHelper.notify(localeCtx, NotificationHelper.CHANNEL_POSTS,
                (60000 + page.id).toInt(), "@${profile.username}",
                profileChanges.joinToString(" · ") { key ->
                    localeCtx.getString(when (key) {
                        "avatar" -> R.string.watch_avatar
                        "bio" -> R.string.watch_bio
                        "link" -> R.string.watch_link
                        "username" -> R.string.watch_username
                        "notes" -> R.string.watch_notes
                        else -> R.string.watch_privacy
                    })
                }, route = "monitor")
        }

        // ---- notify / auto-download ----
        if (!isNewPage && newCount > 0) {
            if (behavior == BEHAVIOR_AUTODOWNLOAD) {
                autoDownload(newPosts, newStories, newHighlights, page, settings)
            }
            if (behavior == BEHAVIOR_NOTIFY || behavior == BEHAVIOR_AUTODOWNLOAD) {
                if (newPosts.isNotEmpty() && settings.notifyNewPost) {
                    NotificationHelper.notify(
                        localeCtx,
                        NotificationHelper.CHANNEL_POSTS,
                        (NOTIF_POST_BASE + page.id).toInt(),
                        localeCtx.getString(R.string.monitor_post_new, page.username),
                        newPosts.first().caption?.take(120)
                            ?: localeCtx.getString(R.string.archive_type_post),
                        route = "archive",
                    )
                }
                if (newStories.isNotEmpty() && settings.notifyNewStory) {
                    NotificationHelper.notify(
                        localeCtx,
                        NotificationHelper.CHANNEL_STORIES,
                        (NOTIF_STORY_BASE + page.id).toInt(),
                        localeCtx.getString(R.string.monitor_story_new, page.username),
                        "${newStories.size}",
                        route = "monitor",
                    )
                }
                if (newHighlights.isNotEmpty() || removedHighlights > 0) {
                    NotificationHelper.notify(
                        localeCtx,
                        NotificationHelper.CHANNEL_POSTS,
                        (NOTIF_HIGHLIGHT_BASE + page.id).toInt(),
                        localeCtx.getString(R.string.monitor_highlight_new, page.username),
                        newHighlights.joinToString(", ") { it.title } +
                            if (removedHighlights > 0) " · " + localeCtx.getString(R.string.watch_removed_highlights, removedHighlights) else "",
                        route = "monitor",
                    )
                }
            }
        }

        container.monitorRepo.updateCheckResult(
            id = page.id,
            at = now,
            newCount = if (isNewPage) 0 else newCount,
            errorKey = null,
            baselineMediaId = newBaselineMediaId,
            storyIds = JSONArray(storyIdSet).toString(),
            highlightIds = JSONArray(highlightIdSet).toString(),
        )
        container.db.monitorDao().updateProfileBaseline(page.id, profile.id, profile.username,
            profile.fullName ?: profile.username, profile.avatarUrl, snapshot, highlightState.toString())
    }

    private suspend fun autoDownload(
        newPosts: List<PostInfo>,
        newStories: List<com.aumakua.app.engine.SessionApi.StoryItem>,
        newHighlights: List<com.aumakua.app.engine.SessionApi.Highlight>,
        page: MonitoredPageEntity,
        settings: SettingsRepository,
    ) {
        // Full media info (quality variants) for posts resolved via the feed.
        val fullPosts = newPosts.map { p ->
            val id = p.mediaId
            if (id != null) {
                runCatching { container.sessionApi.mediaInfo(id) }.getOrDefault(p)
            } else {
                p
            }
        }
        if (fullPosts.isNotEmpty()) {
            enqueueDownload(
                posts = fullPosts,
                title = "${page.username} · ${fullPosts.size}",
                source = page.profileUrl,
                kind = "MONITOR_AUTO",
                settings = settings,
            )
        }
        if (newStories.isNotEmpty()) {
            val storyPosts = newStories.map { container.sessionApi.storyAsPost(page.username, it) }
            enqueueDownload(
                posts = storyPosts,
                title = "${page.username} · stories",
                source = page.profileUrl,
                kind = "MONITOR_AUTO",
                settings = settings,
            )
        }
        for (h in newHighlights) {
            val media = runCatching { container.sessionApi.highlightMedia(h.id) }
                .getOrDefault(emptyList())
            if (media.isNotEmpty()) {
                enqueueDownload(
                    posts = media,
                    title = "${page.username} · ${h.title.ifBlank { "highlight" }}",
                    source = page.profileUrl,
                    kind = "MONITOR_AUTO",
                    settings = settings,
                    forceZip = true,
                )
            }
        }
    }

    private suspend fun enqueueDownload(
        posts: List<PostInfo>,
        title: String,
        source: String,
        kind: String,
        settings: SettingsRepository,
        forceZip: Boolean = false,
    ) {
        if (posts.isEmpty()) return
        val mode = if (forceZip || posts.size > 1 || posts.first().items.size > 1) {
            DownloadWorker.MODE_ZIP
        } else {
            DownloadWorker.MODE_FILES
        }
        DownloadLauncher.launch(
            container,
            DownloadLauncher.Request(
                posts = posts,
                title = title,
                source = source,
                kind = kind,
                mode = mode,
                quality = settings.defaultQuality,
                notify = true,
            ),
        )
    }

    private fun parseIdSet(json: String): Set<String> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { arr.getString(it) }.toSet()
    } catch (_: Throwable) {
        emptySet()
    }

    companion object {
        const val KEY_PAGE_ID = "page_id"
        const val KEY_BEHAVIOR = "behavior"
        const val KEY_TRIGGER = "trigger"
        const val TRIGGER_MANUAL = "manual"
        const val TRIGGER_SCHEDULE = "schedule"
        const val TRIGGER_AUTO = "auto"
        const val BEHAVIOR_NOTIFY = "NOTIFY"
        const val BEHAVIOR_AUTODOWNLOAD = "AUTODOWNLOAD"

        private const val NOTIF_SESSION = 9001
        private const val NOTIF_MONITOR_FAIL = 9002
        private const val NOTIF_POST_BASE = 100000
        private const val NOTIF_STORY_BASE = 200000
        private const val NOTIF_HIGHLIGHT_BASE = 300000

        fun uniqueName(pageId: Long) = "monitor_${pageId}"
    }
}
