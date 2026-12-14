package com.aumakua.app.engine

/** A separate-file task owns exactly one rendition, not an entire carousel.
 * Unresolved summaries stay independent and are expanded by their own worker. */
object DownloadUnits {
    fun posts(posts: List<PostInfo>): List<PostInfo> = posts.flatMap { post ->
        if (post.items.isEmpty()) listOf(post) else post.items.map { item -> post.copy(items = listOf(item), sourceItemCount = maxOf(post.sourceItemCount, post.items.size)) }
    }
}
