package com.aumakua.app.engine

/** Completed/canceled files are disposable immediately. Paused/queued/running are never
 * evicted by a cache sweep. Failed attempts have a 24-hour automatic retry window. */
object StoragePolicy {
    const val RETENTION_MS = 24 * 60 * 60 * 1000L
    fun mayRemove(state: String?, finishedAt: Long?, modifiedAt: Long, now: Long, manual: Boolean): Boolean = when (state) {
        "RUNNING", "QUEUED", "PAUSED" -> false
        "DONE", "CANCELED" -> true
        "FAILED" -> manual || now - (finishedAt ?: modifiedAt) >= RETENTION_MS
        null -> now - modifiedAt >= RETENTION_MS
        else -> false
    }
}
