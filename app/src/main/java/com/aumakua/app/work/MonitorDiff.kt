package com.aumakua.app.work

import com.aumakua.app.engine.PostInfo

/** Pure baseline/delta rules shared by MonitorWorker and deterministic regression tests. */
internal object MonitorDiff {
    data class Highlights(val changedIds: Set<String>, val removedCount: Int)

    fun postsSinceBaseline(
        postsNewestFirst: List<PostInfo>,
        baselineMediaId: String?,
        firstCheck: Boolean,
        lastCheckedAtMillis: Long?,
        addedAtMillis: Long,
    ): List<PostInfo> {
        if (firstCheck) return emptyList()
        val baselineIndex = baselineMediaId?.let { baseline -> postsNewestFirst.indexOfFirst {
            it.mediaId == baseline || it.shortcode == baseline
        } } ?: -1
        return if (baselineIndex >= 0) postsNewestFirst.take(baselineIndex) else {
            val sinceSeconds = (lastCheckedAtMillis ?: addedAtMillis) / 1000
            postsNewestFirst.filter { (it.takenAt ?: 0) > sinceSeconds }
        }
    }

    fun newStories(currentIds: List<String>, previousIds: Set<String>, firstCheck: Boolean): List<String> =
        if (firstCheck) emptyList() else currentIds.filter { it !in previousIds }.distinct()

    fun highlights(
        current: Map<String, String>,
        previousIds: Set<String>,
        previousSnapshot: Map<String, String>?,
        firstCheck: Boolean,
    ): Highlights {
        if (firstCheck) return Highlights(emptySet(), 0)
        val changed = current.filter { (id, snapshot) ->
            id !in previousIds || previousSnapshot != null && previousSnapshot[id].orEmpty() != snapshot
        }.keys
        val removed = previousSnapshot?.keys?.count { it !in current } ?: 0
        return Highlights(changed, removed)
    }

    fun rememberIds(previous: Set<String>, current: List<String>, limit: Int = 200): List<String> =
        (previous + current).toList().takeLast(limit.coerceAtLeast(0))

    fun newestMediaId(postsNewestFirst: List<PostInfo>): String? =
        postsNewestFirst.firstOrNull()?.let { it.mediaId ?: it.shortcode }
}
