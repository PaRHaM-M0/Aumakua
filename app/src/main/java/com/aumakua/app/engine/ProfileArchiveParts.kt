package com.aumakua.app.engine

/** Boundaries are posts, never individual slides of a carousel. */
object ProfileArchiveParts {
    const val POSTS_PER_ZIP = 500
    fun <T> split(posts: List<T>): List<List<T>> = posts.chunked(POSTS_PER_ZIP)
}
