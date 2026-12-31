package com.aumakua.app.engine

/**
 * Core domain models for resolved Instagram content. JSON (de)serialization
 * is hand-written with org.json so workers can pass these across process
 * boundaries without extra dependencies.
 */
data class VideoVariant(
    val url: String,
    val width: Int,
    val height: Int,
    val bitrate: Int?,
)

data class MediaItem(
    /** 1-based position inside the post. */
    val index: Int,
    val isVideo: Boolean,
    val imageUrl: String?,
    val videoVariants: List<VideoVariant>,
    val mediaId: String?,
) {
    val bestImageUrl: String? get() = imageUrl
    fun playableUrl(): String? = videoVariants.maxByOrNull { it.height * 100000 + (it.bitrate ?: 0) }?.url
}

enum class PostType { POST, REEL, STORY, HIGHLIGHT }

data class TaggedUser(val username: String)

data class PostInfo(
    val mediaId: String?,
    val shortcode: String?,
    val permalink: String,
    val type: PostType,
    val caption: String?,
    /** Publish time, epoch seconds. */
    val takenAt: Long?,
    val receivedAt: Long,
    val ownerUsername: String,
    val ownerUrl: String,
    val likeCount: Long?,
    val commentCount: Long?,
    val viewCount: Long?,
    val location: String?,
    val taggedUsers: List<TaggedUser>,
    val hashtags: List<String>,
    val items: List<MediaItem>,
    val thumbUrl: String?,
    val previewUrls: List<String> = emptyList(),
    /** Original resolved collection size, retained when an independent task owns one item. */
    val sourceItemCount: Int = 0,
    /** Explicit platform coauthors, distinct from tagged users and caption text. */
    val collaborators: List<String> = emptyList(),
) {
    /** True only when Instagram identifies this account as the media owner or a coauthor. */
    fun isOwnedOrCollaboratedBy(username: String): Boolean = username.isNotBlank() &&
        (ownerUsername.equals(username, ignoreCase = true) || collaborators.any { it.equals(username, ignoreCase = true) })

    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        putOpt("mediaId", mediaId)
        putOpt("shortcode", shortcode)
        put("permalink", permalink)
        put("type", type.name)
        putOpt("caption", caption)
        putOpt("takenAt", takenAt)
        put("receivedAt", receivedAt)
        put("ownerUsername", ownerUsername)
        put("ownerUrl", ownerUrl)
        putOpt("likeCount", likeCount)
        putOpt("commentCount", commentCount)
        putOpt("viewCount", viewCount)
        putOpt("location", location)
        put(
            "taggedUsers",
            org.json.JSONArray(taggedUsers.map { org.json.JSONObject().put("username", it.username) }),
        )
        put("hashtags", org.json.JSONArray(hashtags))
        putOpt("thumbUrl", thumbUrl)
        put("sourceItemCount", sourceItemCount)
        put("previewUrls", org.json.JSONArray(previewUrls))
        put("collaborators", org.json.JSONArray(collaborators))
        put(
            "items",
            org.json.JSONArray(items.map { item ->
                org.json.JSONObject().apply {
                    put("index", item.index)
                    put("isVideo", item.isVideo)
                    putOpt("imageUrl", item.imageUrl)
                    putOpt("mediaId", item.mediaId)
                    put(
                        "videoVariants",
                        org.json.JSONArray(item.videoVariants.map { v ->
                            org.json.JSONObject().apply {
                                put("url", v.url)
                                put("width", v.width)
                                put("height", v.height)
                                putOpt("bitrate", v.bitrate)
                            }
                        }),
                    )
                }
            }),
        )
    }

    companion object {
        fun fromJson(o: org.json.JSONObject): PostInfo {
            fun str(k: String): String? = if (o.has(k) && !o.isNull(k)) o.getString(k) else null
            fun long(k: String): Long? = if (o.has(k) && !o.isNull(k)) o.getLong(k) else null
            val itemsArr = o.getJSONArray("items")
            val items = (0 until itemsArr.length()).map { i ->
                val it = itemsArr.getJSONObject(i)
                val variantsArr = it.getJSONArray("videoVariants")
                MediaItem(
                    index = it.getInt("index"),
                    isVideo = it.getBoolean("isVideo"),
                    imageUrl = if (it.has("imageUrl") && !it.isNull("imageUrl")) {
                        it.getString("imageUrl")
                    } else {
                        null
                    },
                    videoVariants = (0 until variantsArr.length()).map { vi ->
                        val v = variantsArr.getJSONObject(vi)
                        VideoVariant(
                            url = v.getString("url"),
                            width = v.optInt("width"),
                            height = v.optInt("height"),
                            bitrate = if (v.has("bitrate") && !v.isNull("bitrate")) {
                                v.getInt("bitrate")
                            } else {
                                null
                            },
                        )
                    },
                    mediaId = if (it.has("mediaId") && !it.isNull("mediaId")) {
                        it.getString("mediaId")
                    } else {
                        null
                    },
                )
            }
            val taggedArr = o.optJSONArray("taggedUsers") ?: org.json.JSONArray()
            val hashArr = o.optJSONArray("hashtags") ?: org.json.JSONArray()
            return PostInfo(
                mediaId = str("mediaId"),
                shortcode = str("shortcode"),
                permalink = o.getString("permalink"),
                type = PostType.valueOf(o.getString("type")),
                caption = str("caption"),
                takenAt = long("takenAt"),
                receivedAt = o.getLong("receivedAt"),
                ownerUsername = o.getString("ownerUsername"),
                ownerUrl = o.getString("ownerUrl"),
                likeCount = long("likeCount"),
                commentCount = long("commentCount"),
                viewCount = long("viewCount"),
                location = str("location"),
                taggedUsers = (0 until taggedArr.length()).map {
                    TaggedUser(taggedArr.getJSONObject(it).getString("username"))
                },
                hashtags = (0 until hashArr.length()).map { hashArr.getString(it) },
                items = items,
                sourceItemCount = o.optInt("sourceItemCount", 0),
                thumbUrl = str("thumbUrl"),
                previewUrls = o.optJSONArray("previewUrls")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                collaborators = o.optJSONArray("collaborators")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            )
        }
    }
}
