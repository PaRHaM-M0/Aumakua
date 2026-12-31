package com.aumakua.app.di

import android.content.Context
import androidx.room.withTransaction
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.data.db.AppDatabase
import com.aumakua.app.data.db.ArchiveEntity
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.engine.EmbedResolver
import com.aumakua.app.engine.MediaDownloader
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.SessionApi
import org.json.JSONArray
import org.json.JSONObject

/** Manual dependency container (no Hilt — keeps the build simple). */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val db: AppDatabase = AppDatabase.get(appContext)
    val settings = SettingsRepository(appContext)
    val favorites = com.aumakua.app.data.FavoritesRepository(appContext)
    val session = SessionStore(appContext)
    val instagramGuestCooldown = com.aumakua.app.engine.RequestCooldown(
        read = { settings.instagramGuestRetryAfterAt }, write = { settings.instagramGuestRetryAfterAt = it })
    val publicClient = com.aumakua.app.engine.PublicInstagramClient(cooldown = instagramGuestCooldown)
    fun publicAccountMode(): Boolean = settings.publicAccountUserId != null &&
        settings.publicAccountUserId == session.userId() && session.isLoggedIn()
    private val instagramBrowser = com.aumakua.app.ui.browser.InstagramBrowserGateway(appContext, session)
    val sessionApi = SessionApi(session, publicClient, publicAccountEnabled = { publicAccountMode() },
        accountGraph = instagramBrowser::graph, accountRead = instagramBrowser::get)
    fun logout() {
        settings.publicAccountUserId = null
        session.clear()
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        android.webkit.CookieManager.getInstance().flush()
    }
    val homeStories = com.aumakua.app.engine.HomeStories(appContext)
    val embed = EmbedResolver(publicClient)
    val profileCovers = com.aumakua.app.engine.ProfileCoverResolver(load = { code, kind -> embed.resolve(code, kind).post })
    val downloader = MediaDownloader(appContext)

    val archiveRepo = ArchiveRepository(db)
    val downloadsRepo = DownloadsRepository(db)
    val monitorRepo = MonitorRepository(db)
    val schedulesRepo = SchedulesRepository(db)
}

class ArchiveRepository(private val db: AppDatabase) {
    fun observeAll() = db.archiveDao().observeAll()
    fun search(query: String, sortBy: String, desc: Boolean) =
        db.archiveDao().search(query, sortBy, desc)
    fun observeCount() = db.archiveDao().observeCount()

    suspend fun getAll() = db.archiveDao().getAll()
    suspend fun delete(ids: List<String>) = db.archiveDao().deleteByIds(ids)
    suspend fun clear() = db.archiveDao().clear()

    /** Archives metadata for a downloaded post (idempotent). */
    suspend fun archivePost(post: PostInfo, localPaths: List<String>, autoMetadata: Boolean) {
        if (!autoMetadata) return
        val id = post.mediaId ?: post.shortcode ?: post.permalink
        if (id.isBlank()) return
        db.withTransaction {
            val previous = db.archiveDao().getById(id)
            val oldPaths = previous?.localPaths?.let { text ->
                val array = JSONArray(text)
                (0 until array.length()).map { array.getString(it) }
            }.orEmpty()
            val combinedPaths = (oldPaths + localPaths).distinct()
            db.archiveDao().upsert(
                ArchiveEntity(
                    id = id,
                    shortcode = post.shortcode,
                    url = post.permalink,
                    type = post.type.name,
                    caption = post.caption,
                    takenAt = post.takenAt,
                    receivedAt = post.receivedAt,
                    pageUsername = post.ownerUsername,
                    pageUrl = post.ownerUrl,
                    likeCount = post.likeCount,
                    commentCount = post.commentCount,
                    viewCount = post.viewCount,
                    location = post.location,
                    taggedUsers = JSONArray(post.taggedUsers.map { it.username }).toString(),
                    hashtags = JSONArray(post.hashtags).toString(),
                    itemCount = maxOf(post.items.size, post.sourceItemCount, previous?.itemCount ?: 0),
                    thumbUrl = post.thumbUrl,
                    localPaths = JSONArray(combinedPaths).toString(),
                ),
            )
        }
    }

    /** Full JSON export of the archive (for manual backup). */
    suspend fun exportJson(): String {
        val all = getAll()
        val root = JSONObject()
        root.put("app", "Aumakua")
        root.put("exported_at", System.currentTimeMillis())
        root.put("count", all.size)
        val arr = JSONArray()
        all.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    putOpt("shortcode", e.shortcode)
                    put("url", e.url)
                    put("type", e.type)
                    putOpt("caption", e.caption)
                    putOpt("published_at", e.takenAt)
                    put("received_at", e.receivedAt)
                    put("page", e.pageUsername)
                    put("page_url", e.pageUrl)
                    putOpt("likes", e.likeCount)
                    putOpt("comments", e.commentCount)
                    putOpt("views", e.viewCount)
                    putOpt("location", e.location)
                    put("tagged_users", JSONArray(e.taggedUsers))
                    put("hashtags", JSONArray(e.hashtags))
                    put("item_count", e.itemCount)
                    putOpt("thumbnail", e.thumbUrl)
                    put("local_paths", JSONArray(e.localPaths))
                },
            )
        }
        root.put("posts", arr)
        return root.toString(2)
    }
}

class DownloadsRepository(private val db: AppDatabase) {
    fun observe(state: String) = db.downloadDao().observe(state)
    suspend fun get(id: Long) = db.downloadDao().getById(id)
    suspend fun clearFinished(): List<com.aumakua.app.data.db.DownloadTaskEntity> = db.withTransaction {
        db.downloadDao().finishedTasks().also { db.downloadDao().clearFinished() }
    }
    suspend fun cancel(id: Long) = db.downloadDao().cancelActive(id, System.currentTimeMillis())
}

class MonitorRepository(private val db: AppDatabase) {
    fun observeAll() = db.monitorDao().observeAll()
    suspend fun getActive() = db.monitorDao().getActive()
    suspend fun getById(id: Long) = db.monitorDao().getById(id)
    suspend fun getByUsername(username: String) = db.monitorDao().getByUsername(username)
    suspend fun insert(page: com.aumakua.app.data.db.MonitoredPageEntity) =
        db.monitorDao().insert(page)
    suspend fun update(page: com.aumakua.app.data.db.MonitoredPageEntity) =
        db.monitorDao().update(page)
    suspend fun delete(page: com.aumakua.app.data.db.MonitoredPageEntity) =
        db.monitorDao().delete(page)
    suspend fun updateCheckResult(
        id: Long,
        at: Long,
        newCount: Int,
        errorKey: String?,
        baselineMediaId: String?,
        storyIds: String,
        highlightIds: String,
    ) = db.monitorDao().updateCheckResult(
        id, at, newCount, errorKey, baselineMediaId, storyIds, highlightIds,
    )
}

class SchedulesRepository(private val db: AppDatabase) {
    fun observeAll() = db.scheduleDao().observeAll()
    fun observeById(id: Long) = db.scheduleDao().observeById(id)
    suspend fun getEnabled() = db.scheduleDao().getEnabled()
    suspend fun getById(id: Long) = db.scheduleDao().getById(id)
    suspend fun insert(schedule: com.aumakua.app.data.db.ScheduleEntity) =
        db.scheduleDao().insert(schedule)
    suspend fun update(schedule: com.aumakua.app.data.db.ScheduleEntity) =
        db.scheduleDao().update(schedule)
    suspend fun delete(schedule: com.aumakua.app.data.db.ScheduleEntity) =
        db.scheduleDao().delete(schedule)
    suspend fun markRun(id: Long, at: Long) = db.scheduleDao().markRun(id, at)
}
