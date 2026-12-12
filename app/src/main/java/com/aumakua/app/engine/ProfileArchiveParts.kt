package com.aumakua.app.engine

/** Boundaries are posts, never individual slides of a carousel. */
object ProfileArchiveParts {
    fun validateCount(expected: Long?, discovered: Int) {
        if (expected != null && expected >= 0 && discovered.toLong() < expected)
            throw com.aumakua.app.core.AppError.PublicAccessBlocked(
                "profile-archive-incomplete:expected=$expected:seen=$discovered")
    }
    const val POSTS_PER_ZIP = 500
    fun <T> split(posts: List<T>): List<List<T>> = posts.chunked(POSTS_PER_ZIP)
}
