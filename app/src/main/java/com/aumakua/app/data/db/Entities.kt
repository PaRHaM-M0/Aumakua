package com.aumakua.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One archived post/metadata record (no media bytes — files stay in Downloads). */
@Entity(tableName = "archive")
data class ArchiveEntity(
    /** Instagram media id, falling back to shortcode. */
    @PrimaryKey val id: String,
    val shortcode: String?,
    val url: String,
    /** POST / REEL / STORY / HIGHLIGHT */
    val type: String,
    val caption: String?,
    /** Publish time, epoch seconds (Instagram taken_at). */
    val takenAt: Long?,
    /** Time we downloaded/received it, epoch millis. */
    val receivedAt: Long,
    val pageUsername: String,
    val pageUrl: String,
    val likeCount: Long?,
    val commentCount: Long?,
    val viewCount: Long?,
    val location: String?,
    /** JSON array of {"username": "..."} */
    val taggedUsers: String,
    /** JSON array of "#tag" strings */
    val hashtags: String,
    val itemCount: Int,
    val thumbUrl: String?,
    /** JSON array of local file paths (may be empty). */
    val localPaths: String,
)

/** A download job shown in the Downloads screen. */
@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val source: String,
    /** SINGLE / GROUP / ZIP / MONITOR_AUTO */
    val kind: String,
    /** QUEUED / RUNNING / PAUSED / DONE / FAILED / CANCELED */
    val state: String,
    val progress: Int,
    val totalItems: Int,
    val doneItems: Int,
    val errorKey: String?,
    val errorDetail: String?,
    val outputPath: String?,
    val createdAt: Long,
    val finishedAt: Long?,
    /** JSON request payload so failed tasks can be retried verbatim. */
    val payload: String?,
    /** FILES / ZIP — preserved for retry. */
    val mode: String,
    @androidx.room.ColumnInfo(defaultValue = "0") val bytesPerSecond: Long = 0,
    @androidx.room.ColumnInfo(defaultValue = "-1") val etaSeconds: Long = -1,
    @androidx.room.ColumnInfo(defaultValue = "0") val transferredBytes: Long = 0,
    @androidx.room.ColumnInfo(defaultValue = "-1") val transferTotalBytes: Long = -1,
    /** Active worker time, excluding queued and paused time; includes metadata/mux/export. */
    @androidx.room.ColumnInfo(defaultValue = "0") val activeMillis: Long = 0,
    /** Effective saved media bytes / active time, not a fabricated wire-speed measurement. */
    @androidx.room.ColumnInfo(defaultValue = "0") val averageBytesPerSecond: Long = 0,

)

/** A page watched for new posts/stories/highlights. */
@Entity(tableName = "monitored_pages")
data class MonitoredPageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val username: String,
    val displayName: String,
    val profileUrl: String,
    val avatarUrl: String?,
    val active: Boolean = true,
    /** NOTIFY / AUTODOWNLOAD */
    val behavior: String,
    /** Newest post id recorded at first successful check (baseline). */
    val baselineMediaId: String?,
    /** JSON array of story ids seen at baseline / last check. */
    val baselineStoryIds: String,
    /** JSON array of highlight ids seen at baseline / last check. */
    val baselineHighlightIds: String,
    val lastCheckedAt: Long?,
    val lastNewCount: Int,
    val lastErrorKey: String?,
    val addedAt: Long,
    @androidx.room.ColumnInfo(defaultValue = "'posts,stories,highlights'")
    val watchOptions: String = "posts,stories,highlights",
    val instagramId: String? = null,
    val profileSnapshot: String? = null,
    val highlightSnapshot: String? = null,
)

/** User-defined recurring check (custom time + days of week). */
@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val hour: Int,
    val minute: Int,
    /** Bit 0 = Sunday … bit 6 = Saturday (Calendar.DAY_OF_WEEK - 1). */
    val daysMask: Int,
    /** NOTIFY / AUTODOWNLOAD */
    val behavior: String,
    /** null = all monitored pages */
    val targetPageId: Long?,
    val enabled: Boolean = true,
    val lastRunAt: Long?,
    val createdAt: Long,
)
