package com.aumakua.app.engine

import com.aumakua.app.core.AppError

object ProfileMedia {
    fun avatar(profile: SessionApi.Profile): PostInfo {
        val url = profile.avatarUrl ?: throw AppError.NotFound
        return PostInfo(mediaId = "avatar:${profile.id.ifBlank { profile.username }}", shortcode = null,
            permalink = "https://www.instagram.com/${profile.username}/", type = PostType.POST,
            caption = null, takenAt = null, receivedAt = System.currentTimeMillis(),
            ownerUsername = profile.username, ownerUrl = "https://www.instagram.com/${profile.username}/",
            likeCount = null, commentCount = null, viewCount = null, location = null,
            taggedUsers = emptyList(), hashtags = emptyList(), thumbUrl = url,
            items = listOf(MediaItem(1, false, url, emptyList(), "avatar:${profile.id}")))
    }
}
