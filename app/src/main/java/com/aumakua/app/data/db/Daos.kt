package com.aumakua.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ArchiveDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ArchiveEntity)

    @Query("SELECT * FROM archive ORDER BY receivedAt DESC")
    fun observeAll(): Flow<List<ArchiveEntity>>

    @Query("SELECT * FROM archive ORDER BY receivedAt DESC")
    suspend fun getAll(): List<ArchiveEntity>

    @Query(
        """
        SELECT * FROM archive
        WHERE (:query = '' OR pageUsername LIKE '%' || :query || '%'
            OR caption LIKE '%' || :query || '%'
            OR id LIKE '%' || :query || '%'
            OR shortcode LIKE '%' || :query || '%'
            OR url LIKE '%' || :query || '%'
            OR location LIKE '%' || :query || '%')
        ORDER BY
            CASE WHEN :sortBy = 'received' AND :desc = 1 THEN receivedAt END DESC,
            CASE WHEN :sortBy = 'received' AND :desc = 0 THEN receivedAt END ASC,
            CASE WHEN :sortBy = 'published' AND :desc = 1 THEN takenAt END DESC,
            CASE WHEN :sortBy = 'published' AND :desc = 0 THEN takenAt END ASC,
            CASE WHEN :sortBy = 'page' AND :desc = 1 THEN pageUsername END DESC,
            CASE WHEN :sortBy = 'page' AND :desc = 0 THEN pageUsername END ASC,
            CASE WHEN :sortBy = 'type' AND :desc = 1 THEN type END DESC,
            CASE WHEN :sortBy = 'type' AND :desc = 0 THEN type END ASC
        """,
    )
    fun search(query: String, sortBy: String, desc: Boolean): Flow<List<ArchiveEntity>>

    @Query("SELECT * FROM archive WHERE id = :id")
    suspend fun getById(id: String): ArchiveEntity?

    @Query("DELETE FROM archive WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM archive WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM archive")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM archive")
    fun observeCount(): Flow<Int>
}

@Dao
interface DownloadDao {
    @Query("UPDATE download_tasks SET state = 'CANCELED', finishedAt = :now, bytesPerSecond = 0, etaSeconds = -1 WHERE id = :id AND state IN ('QUEUED','RUNNING','PAUSED')")
    suspend fun cancelActive(id: Long, now: Long)

    @Query("UPDATE download_tasks SET state = :state, finishedAt = :now, errorKey = :errorKey, errorDetail = :errorDetail, outputPath = :output, bytesPerSecond = 0, etaSeconds = -1 WHERE id = :id AND state = 'RUNNING'")
    suspend fun finishActive(id: Long, state: String, now: Long, errorKey: String?, errorDetail: String?, output: String?): Int

    @Query("UPDATE download_tasks SET bytesPerSecond = :speed, etaSeconds = :eta, transferredBytes = :bytes, transferTotalBytes = :total WHERE id = :id AND state = 'RUNNING'")
    suspend fun telemetry(id: Long, speed: Long, eta: Long, bytes: Long, total: Long)

    @Query("UPDATE download_tasks SET activeMillis = activeMillis + :millis, " +
        "averageBytesPerSecond = CASE WHEN activeMillis + :millis > 0 THEN " +
        "CAST(transferredBytes * 1000.0 / (activeMillis + :millis) AS INTEGER) ELSE 0 END WHERE id = :id")
    suspend fun addActiveTime(id: Long, millis: Long)

    @Query("SELECT * FROM download_tasks")
    suspend fun allTasks(): List<DownloadTaskEntity>

    @Query("UPDATE download_tasks SET state = 'PAUSED', bytesPerSecond = 0, etaSeconds = -1 WHERE id = :id AND state IN ('RUNNING','QUEUED')")
    suspend fun pause(id: Long)

    @Query("UPDATE download_tasks SET state = 'QUEUED', finishedAt = NULL, errorKey = NULL, errorDetail = NULL WHERE id = :id AND state = 'PAUSED'")
    suspend fun resume(id: Long)

    @Insert
    suspend fun insert(task: DownloadTaskEntity): Long

    @Delete
    suspend fun delete(task: DownloadTaskEntity)

    @Update
    suspend fun update(task: DownloadTaskEntity)

    @Query(
        "UPDATE download_tasks SET state = :state, progress = CASE WHEN :state = 'RUNNING' THEN MAX(progress, :progress) ELSE :progress END, " +
            "doneItems = CASE WHEN :state = 'RUNNING' THEN MAX(doneItems, :doneItems) ELSE :doneItems END " +
            "WHERE id = :id AND state IN ('RUNNING','QUEUED')",
    )
    suspend fun updateProgress(id: Long, state: String, progress: Int, doneItems: Int)

    @Query(
        """
        UPDATE download_tasks SET state = :state, finishedAt = :now,
            errorKey = :errorKey, errorDetail = :errorDetail, outputPath = :outputPath
        WHERE id = :id
        """,
    )
    suspend fun updateFinished(
        id: Long,
        state: String,
        now: Long,
        errorKey: String?,
        errorDetail: String?,
        outputPath: String?,
    )

    @Query("UPDATE download_tasks SET totalItems = :total WHERE id = :id")
    suspend fun updateTotal(id: Long, total: Int)

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun getById(id: Long): DownloadTaskEntity?

    @Query(
        """
        SELECT * FROM download_tasks
        WHERE (:state = '' OR state = :state)
        ORDER BY createdAt DESC
        """,
    )
    fun observe(state: String): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE state IN ('DONE','FAILED','CANCELED')")
    suspend fun finishedTasks(): List<DownloadTaskEntity>

    @Query("DELETE FROM download_tasks WHERE state IN ('DONE','FAILED','CANCELED')")
    suspend fun clearFinished()

    @Query("DELETE FROM download_tasks")
    suspend fun clearAll()
}

@Dao
interface MonitorDao {
    @Query("UPDATE monitored_pages SET instagramId = :instagramId, username = :username, displayName = :displayName, avatarUrl = :avatarUrl, profileUrl = 'https://www.instagram.com/' || :username || '/', profileSnapshot = :snapshot, highlightSnapshot = :highlights WHERE id = :id")
    suspend fun updateProfileBaseline(id: Long, instagramId: String, username: String, displayName: String,
        avatarUrl: String?, snapshot: String, highlights: String)

    @Insert
    suspend fun insert(page: MonitoredPageEntity): Long

    @Update
    suspend fun update(page: MonitoredPageEntity)

    @Delete
    suspend fun delete(page: MonitoredPageEntity)

    @Query("SELECT * FROM monitored_pages ORDER BY username ASC")
    fun observeAll(): Flow<List<MonitoredPageEntity>>

    @Query("SELECT * FROM monitored_pages WHERE active = 1")
    suspend fun getActive(): List<MonitoredPageEntity>

    @Query("SELECT * FROM monitored_pages WHERE id = :id")
    suspend fun getById(id: Long): MonitoredPageEntity?

    @Query("SELECT * FROM monitored_pages WHERE username = :username LIMIT 1")
    suspend fun getByUsername(username: String): MonitoredPageEntity?

    @Query(
        """
        UPDATE monitored_pages SET lastCheckedAt = :at, lastNewCount = :newCount,
            lastErrorKey = :errorKey, baselineMediaId = COALESCE(:baselineMediaId, baselineMediaId),
            baselineStoryIds = :storyIds, baselineHighlightIds = :highlightIds
        WHERE id = :id
        """,
    )
    suspend fun updateCheckResult(
        id: Long,
        at: Long,
        newCount: Int,
        errorKey: String?,
        baselineMediaId: String?,
        storyIds: String,
        highlightIds: String,
    )
}

@Dao
interface ScheduleDao {
    @Insert
    suspend fun insert(schedule: ScheduleEntity): Long

    @Update
    suspend fun update(schedule: ScheduleEntity)

    @Delete
    suspend fun delete(schedule: ScheduleEntity)

    @Query("SELECT * FROM schedules ORDER BY hour ASC, minute ASC")
    fun observeAll(): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules WHERE enabled = 1")
    suspend fun getEnabled(): List<ScheduleEntity>

    @Query("SELECT * FROM schedules WHERE id = :id")
    suspend fun getById(id: Long): ScheduleEntity?

    @Query("UPDATE schedules SET lastRunAt = :at WHERE id = :id")
    suspend fun markRun(id: Long, at: Long)

    @Query("SELECT * FROM schedules WHERE id = :id")
    fun observeById(id: Long): Flow<ScheduleEntity?>
}
