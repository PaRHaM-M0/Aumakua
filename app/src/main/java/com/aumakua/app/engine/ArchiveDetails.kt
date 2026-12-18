package com.aumakua.app.engine

import com.aumakua.app.core.AppError

/** Refreshes archive metadata without routing another provider through Instagram.
 * Stored captions/stats survive missing optional fields in a later response.
 */
object ArchiveDetails {
    fun merge(stored: PostInfo, refreshed: PostInfo): PostInfo {
        if (stored.shortcode != null && refreshed.shortcode != null && stored.shortcode != refreshed.shortcode)
            throw AppError.PublicAccessBlocked("archive-post-identity-changed")
        return refreshed.copy(
        shortcode = refreshed.shortcode ?: stored.shortcode,
        ownerUsername = refreshed.ownerUsername.ifBlank { stored.ownerUsername },
        ownerUrl = refreshed.ownerUrl.ifBlank { stored.ownerUrl },
        mediaId = stored.mediaId, permalink = stored.permalink, receivedAt = stored.receivedAt,
        caption = refreshed.caption?.takeIf { it.isNotBlank() } ?: stored.caption,
        takenAt = refreshed.takenAt ?: stored.takenAt,
        likeCount = refreshed.likeCount ?: stored.likeCount,
        commentCount = refreshed.commentCount ?: stored.commentCount,
        viewCount = refreshed.viewCount ?: stored.viewCount,
        location = refreshed.location ?: stored.location,
        thumbUrl = refreshed.thumbUrl ?: stored.thumbUrl,
        taggedUsers = refreshed.taggedUsers.ifEmpty { stored.taggedUsers },
        hashtags = refreshed.hashtags.ifEmpty { stored.hashtags },
        )
    }

    fun external(stored: PostInfo, media: List<ExternalMedia>): PostInfo {
        if (media.isEmpty()) throw AppError.NotFound
        val expected = stored.mediaId?.substringAfter(':')
        val matched = media.firstOrNull { it.id == expected || it.id.substringBefore(':') == expected }
            ?: throw AppError.ExternalAccessBlocked("archive-media-identity-changed")
        return merge(stored, stored.copy(
            caption = matched.caption,
            ownerUsername = matched.collectionOwner ?: matched.owner,
            thumbUrl = matched.thumbnail,
            items = media.mapIndexed { index, item -> MediaItem(index + 1, item.isVideo,
                item.thumbnail ?: item.directUrl?.takeIf { !item.isVideo }, emptyList(), item.id) },
        ))
    }
}
