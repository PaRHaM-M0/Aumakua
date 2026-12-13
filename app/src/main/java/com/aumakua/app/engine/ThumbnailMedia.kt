package com.aumakua.app.engine

/** Downloads only the served preview image, never the video's media variants. */
object ThumbnailMedia {
    fun from(post: PostInfo): PostInfo? {
        val url = post.thumbUrl ?: post.items.firstNotNullOfOrNull { it.imageUrl } ?: return null
        return post.copy(mediaId = "thumbnail:${post.mediaId ?: post.permalink}", caption = null,
            items = listOf(MediaItem(1, false, url, emptyList(), null)), thumbUrl = url)
    }

    fun from(media: ExternalMedia, source: String): PostInfo? {
        val url = media.thumbnail ?: return null
        return PostInfo("thumbnail:${media.id}", null, source, PostType.POST, null, null,
            System.currentTimeMillis(), media.owner, source, null, null, null, null,
            emptyList(), emptyList(), listOf(MediaItem(1, false, url, emptyList(), null)), url)
    }
}
