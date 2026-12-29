package com.aumakua.app.engine

/** A separate-file task owns exactly one rendition, not an entire carousel.
 * Unresolved summaries stay independent and are expanded by their own worker. */
object DownloadUnits {
    /** An explicit ZIP action is never partitioned by owner or post count. */
    fun groups(posts: List<PostInfo>, zip: Boolean): List<List<PostInfo>> =
        if (posts.isEmpty()) emptyList() else if (zip) listOf(posts) else posts(posts).map { listOf(it) }

    fun posts(posts: List<PostInfo>): List<PostInfo> = posts.flatMap { post ->
        if (post.items.isEmpty()) listOf(post) else post.items.map { item -> post.copy(items = listOf(item), sourceItemCount = maxOf(post.sourceItemCount, post.items.size)) }
    }

    /** Count the selectable media represented by profile tiles, including unresolved feed summaries. */
    fun selectedItemCount(posts: List<PostInfo>, selected: Set<Int>): Int = selected.sumOf { index ->
        posts.getOrNull(index)?.let { post -> maxOf(1, post.items.size, post.sourceItemCount) } ?: 0
    }
}
