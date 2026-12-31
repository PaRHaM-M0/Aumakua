package com.aumakua.app.engine

/** Boundaries are posts, never individual slides of a carousel. */
object ProfileArchiveParts {
    fun validateCount(expected: Long?, discovered: Int) {
        if (expected != null && expected >= 0 && discovered.toLong() < expected)
            throw com.aumakua.app.core.AppError.PublicAccessBlocked(
                "profile-archive-incomplete:expected=$expected:seen=$discovered")
    }
    fun advance(next: String?, added: Int, seenCursors: MutableSet<String>, emptyPages: Int): Int {
        val empty = if (added == 0) emptyPages + 1 else 0
        if (next != null && (!seenCursors.add(next) || empty >= 3))
            throw com.aumakua.app.core.AppError.PublicAccessBlocked("profile-archive-pagination-stalled")
        return empty
    }
    /** One explicit group download means one ZIP, regardless of post count. */
    fun <T> split(posts: List<T>): List<List<T>> = if (posts.isEmpty()) emptyList() else listOf(posts)
}
