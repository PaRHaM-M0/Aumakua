package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Authenticated Instagram access using the session cookies captured from the
 * official login page. Endpoints are the widely used web/mobile JSON APIs;
 * they are unofficial and may change — every failure is mapped to a typed
 * [AppError] so the UI can explain it honestly.
 */
class SessionApi(private val session: SessionStore, private val publicClient: PublicInstagramClient = PublicInstagramClient(),
    private val publicAccountEnabled: () -> Boolean = { false },
    private val accountWebRequest: (okhttp3.Request) -> okhttp3.Response = Http::execute,
    private val accountGraph: ((String, String?, JSONObject, String) -> JSONObject)? = null,
    private val accountRead: ((String) -> JSONObject)? = null,
    private val publicCollections: (() -> PublicCollectionRouter)? = null,
    private val accountGet: (String, Map<String, String>) -> okhttp3.Response = { url, headers -> Http.get(url, headers) }) {

    data class Profile(
        val id: String,
        val username: String,
        val fullName: String?,
        val avatarUrl: String?,
        val isPrivate: Boolean,
        val mediaCount: Long?,
        val biography: String = "",
        val externalUrl: String = "",
        val followerCount: Long? = null,
        val followingCount: Long? = null,
        val privacyKnown: Boolean = true,
        val avatarPixels: Long = 0,
    )

    private var accountWeb: Pair<String, PublicInstagramClient>? = null
    @Synchronized private fun accountClient(): PublicInstagramClient {
        val saved = requireSession()
        session.assertRequestsAllowed()
        val bytes = (saved.userId + ":" + saved.cookies.toSortedMap().entries.joinToString(";")).toByteArray(Charsets.UTF_8)
        val key = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return accountWeb?.takeIf { it.first == key }?.second ?: PublicInstagramClient(
            account = session, accountRequest = accountWebRequest, accountGraph = accountGraph, accountRead = accountRead).also { accountWeb = key to it }
    }
    private fun webClient(): PublicInstagramClient = if (publicAccountEnabled()) accountClient() else publicClient
    private fun mediaAccess(profile: Profile): Boolean = privateAccess(profile) || publicAccountEnabled().also {
        if (it) requireSession()
    }

    private fun requireSession(): SessionStore.Session =
        session.get() ?: throw AppError.LoginRequired

    private fun authHeaders(web: Boolean = true): Map<String, String> {
        val s = requireSession()
        session.assertRequestsAllowed()
        return buildMap {
            put("User-Agent", if (web) s.webUserAgent ?: Http.WEB_USER_AGENT else Http.MOBILE_USER_AGENT)
            put("Cookie", s.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            put("X-CSRFToken", s.cookies["csrftoken"] ?: "")
            put("X-IG-App-Id", if (web) Http.WEB_APP_ID else Http.MOBILE_APP_ID)
            put("X-Requested-With", "XMLHttpRequest")
            put("Accept", "*/*")
            put("Accept-Language", "en-US,en;q=0.9")
        }
    }

    private fun getJson(url: String, web: Boolean = true, public: Boolean = false): JSONObject {
        val resp = try {
            accountGet(url, if (public) mapOf(
                "User-Agent" to Http.WEB_USER_AGENT, "X-IG-App-Id" to Http.WEB_APP_ID,
                "Accept" to "application/json",
            ) else authHeaders(web))
        } catch (e: AppError) {
            throw e
        } catch (t: Throwable) {
            throw AppError.fromThrowable(t)
        }
        resp.use {
            val body = it.body?.string() ?: ""
            if (!it.isSuccessful) {
                val error = AppError.fromHttp(it.code, body)
                session.recordRefusal(error, it.header("Retry-After")?.let { header ->
                    (RetryAfter.deadline(header, System.currentTimeMillis()) - System.currentTimeMillis()).coerceAtLeast(0) / 1000 + 1
                })
                throw error
            }
            val json = try { JSONObject(body) } catch (e: Exception) {
                throw AppError.Unknown("non-json Instagram response")
            }
            val message = json.optString("message")
            if (json.optString("status") == "fail" || json.has("errors")) {
                val error = when {
                    message.contains("challenge_required") || json.has("challenge") -> AppError.Challenge
                    message.contains("login_required") -> AppError.LoginRequired
                    InstagramRefusal.isRateLimited(json) -> AppError.RateLimited
                    else -> AppError.Unknown("Instagram rejected the request")
                }
                session.recordRefusal(error)
                throw error
            }
            return json
        }
    }

    // ------------------------------------------------------------------
    // Session validation / identity
    // ------------------------------------------------------------------

    /** Verify a WebView candidate without publishing an unverified session to workers/UI.
     * Uses the web identity endpoint and browser UA matching the actual login client. */
    fun validateCandidate(cookies: Map<String, String>): Profile {
        if (!LoginCookies.ready(cookies)) throw AppError.LoginRequired
        val response = accountGet("https://www.instagram.com/api/v1/accounts/current_user/?edit=true", buildMap {
            put("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            put("User-Agent", Http.WEB_USER_AGENT)
            put("X-IG-App-ID", Http.WEB_APP_ID)
            put("X-Requested-With", "XMLHttpRequest")
            put("Accept", "application/json")
            cookies["csrftoken"]?.let { put("X-CSRFToken", it) }
        })
        return response.use {
            val body = it.body?.string().orEmpty()
            LoginIdentity.parse(it.code, body, cookies.getValue("ds_user_id"))
        }
    }

    /** Returns the signed-in username after validating the session. */
    fun validate(): Profile {
        val saved = requireSession()
        val json = getJson("https://www.instagram.com/api/v1/accounts/current_user/?edit=true", web = true)
        return LoginIdentity.parse(200, json.toString(), saved.userId)
    }

    // ------------------------------------------------------------------
    // Profile / posts
    // ------------------------------------------------------------------

    private val mediaOwners = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val highlightOwners = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val fallbackProfiles = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Profile>>()
    /** Profile identity/privacy is always fetched with the independent guest context. */
    fun invalidateProfile(username: String?) {
        if (username == null) fallbackProfiles.clear() else fallbackProfiles.remove(username.lowercase(java.util.Locale.ROOT))
        publicClient.invalidateProfile(username)
        accountWeb?.second?.invalidateProfile(username)
    }

    fun profileByUsername(username: String): Profile {
        val clean = LinkParser.profileUsername(username)?.lowercase() ?: throw AppError.InvalidLink(username)
        fallbackProfiles[clean]?.takeIf { System.currentTimeMillis() - it.first < 60_000L }?.let { return it.second }
        fun guestIdentity(): Profile = StoryNavigation().profile(clean).also {
            if (fallbackProfiles.size > 100) fallbackProfiles.clear()
            fallbackProfiles[clean] = System.currentTimeMillis() to it
        }
        return try { webClient().profileMetadata(clean).let {
            // An OpenGraph avatar alone is not a usable profile identity for posts.
            if (!it.privacyKnown || it.id.isBlank()) guestIdentity() else it
        } } catch (error: AppError) {
            if (publicAccountEnabled() || (error !is AppError.PublicAccessBlocked && error !is AppError.Unknown && error != AppError.Network)) throw error
            guestIdentity()
        }
    }

    private val privatePermissions = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Boolean>>()
    private fun privateAccess(profile: Profile): Boolean {
        if (!profile.privacyKnown) throw AppError.PublicAccessBlocked("privacy-not-confirmed")
        if (!profile.isPrivate) return false
        requireSession()
        val own = session.userId() == profile.id
        val key = "${session.userId()}:${profile.id}"
        privatePermissions[key]?.takeIf { System.currentTimeMillis() - it.first < 30_000 }?.let {
            return InstagramAccessPolicy.route(true, true, true, it.second, own) == InstagramAccessPolicy.Route.FOLLOWED_PRIVATE
        }
        val following = if (own) true else if (accountGraph != null) accountClient().follows(profile) else getJson(
            "https://i.instagram.com/api/v1/friendships/show/${profile.id}/", web = false)
            .let { (it.optJSONObject("friendship_status") ?: it).optBoolean("following", false) }
        if (privatePermissions.size > 256) privatePermissions.clear()
        privatePermissions[key] = System.currentTimeMillis() to following
        return InstagramAccessPolicy.route(true, true, true, following, own) == InstagramAccessPolicy.Route.FOLLOWED_PRIVATE
    }

    private fun remember(post: PostInfo): PostInfo {
        if (mediaOwners.size > 4096) mediaOwners.clear()
        if (post.ownerUsername.isNotBlank()) {
            post.mediaId?.let { mediaOwners[it] = post.ownerUsername; mediaOwners[it.substringBefore('_')] = post.ownerUsername }
            post.shortcode?.let { mediaOwners[it] = post.ownerUsername }
        }
        return post
    }

    /** Explicit avatar-download enrichment, including guests. Optional HD refusal does not
     * rewrite a signed URL or manufacture a larger image. Access/private gates stay unchanged. */
    fun avatarMedia(profile: Profile): PostInfo {
        return ProfileMedia.avatar(enrichProfile(profile))
    }

    fun enrichProfile(profile: Profile): Profile = webClient().enrichedProfile(profile)

    fun profileById(id: String): Profile {
        if (!id.matches(Regex("[0-9]{1,24}"))) throw AppError.InvalidLink("profile-id")
        return webClient().profileIdentity(id)
    }

    private fun parseProfile(user: JSONObject, username: String): Profile = ProfileParser.parse(user, username)

    /** Recent posts of a profile (up to [limit], newest first). */
    fun recentPosts(username: String, limit: Int = 50): List<PostInfo> {
        val profile = profileByUsername(username)
        return mobileFeedPosts(profile.id, limit, username, authenticated = mediaAccess(profile))
    }

    /** Entire available profile feed, following server cursors without an app-imposed cap. */
    fun allPosts(username: String): List<PostInfo> = allPosts(profileByUsername(username))

    fun allPosts(profile: Profile): List<PostInfo> {
        return mobileFeedPosts(profile.id, Int.MAX_VALUE, profile.username, authenticated = mediaAccess(profile))
    }

    data class ProfilePostsPage(val posts: List<PostInfo>, val nextCursor: String?)

    /** Browsing is page-sized, not an invisible crawl of the entire account plus one
     * metadata request per post. Summary nodes are explicitly non-downloadable. */
    fun profilePostsPage(profile: Profile, cursor: String? = null, reels: Boolean = false): ProfilePostsPage {
        val authenticated = mediaAccess(profile)
        val json = if (reels) (if (authenticated) accountClient() else publicClient).reels(profile.id, profile.username, cursor)
            else if (!authenticated) publicClient.feed(profile.id, cursor)
            else accountClient().accountFeed(profile.username, cursor, profile.id)
        val kind = if (reels) LinkParser.Parsed.Post.Kind.REEL else LinkParser.Parsed.Post.Kind.P
        val items = json.optJSONArray("items") ?: throw AppError.PublicAccessBlocked("profile-page-items")
        val posts = (0 until items.length()).map { i ->
            val node = items.getJSONObject(i)
            val code = node.optString("code").ifBlank { node.optString("shortcode") }.ifBlank {
                runCatching { LinkParser.shortcodeFromMediaId(node.optString("pk").ifBlank { node.optString("id") }.substringBefore('_')) }.getOrDefault("")
            }
            if (code.isBlank()) throw AppError.PublicAccessBlocked("profile-page-code")
            val summary = node.optBoolean("__aumakua_summary")
            val imageCandidates = BestImage.previewCandidates(node)
            val resolved = EmbedResolver.nodeToPost(node, LinkParser.permalink(code, kind), code, kind)
            val post = resolved.copy(ownerUsername = profile.username,
                ownerUrl = "https://www.instagram.com/${profile.username}/", previewUrls = imageCandidates,
                thumbUrl = imageCandidates.firstOrNull() ?: BestImage.from(node),
                sourceItemCount = maxOf(resolved.sourceItemCount, resolved.items.size, mediaItemCountHint(node)))
            remember(if (summary) post.copy(items = emptyList(),
                thumbUrl = post.thumbUrl ?: BestImage.from(node)) else post)
        }
        val next = if (json.optBoolean("more_available")) nextCursor(json, mutableSetOf()) else null
        if (next != null && next == cursor) throw AppError.PublicAccessBlocked("profile-page-cursor-repeated")
        return ProfilePostsPage(posts, next)
    }

    private fun mediaItemCountHint(node: JSONObject): Int = maxOf(
        1,
        node.optInt("carousel_media_count").coerceAtLeast(0),
        node.optJSONArray("carousel_media")?.length() ?: 0,
        node.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")?.length() ?: 0,
    )

    fun resolveBrowserPost(post: PostInfo): PostInfo = if (post.items.isNotEmpty()) post else {
        val code = post.shortcode ?: throw AppError.NotFound
        val kind = if (post.type == PostType.REEL) LinkParser.Parsed.Post.Kind.REEL else LinkParser.Parsed.Post.Kind.P
        val coauthorConfirmedInProfileFeed = post.collaborators.any { it.equals(post.ownerUsername, true) }
        privatePostByCode(post.ownerUsername, code, kind, profileCoauthorConfirmed = coauthorConfirmedInProfileFeed)
    }

    fun monitorPosts(profile: Profile, baseline: String?, firstCheck: Boolean): List<PostInfo> =
        mobileFeedPosts(profile.id, if (firstCheck) 50 else Int.MAX_VALUE, profile.username, baseline, mediaAccess(profile))

    private fun mobileFeedPosts(userId: String, limit: Int, username: String, stopAt: String? = null, authenticated: Boolean = false): List<PostInfo> {
        val out = mutableListOf<PostInfo>()
        val seenMedia = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val json = if (!authenticated) publicClient.feed(userId, cursor)
                else accountClient().accountFeed(username, cursor, userId)
            val items = json.optJSONArray("items") ?: throw AppError.Unknown("Missing feed items")
            for (i in 0 until items.length()) {
                val node = items.getJSONObject(i)
                val pk = node.optString("pk").ifBlank { node.optString("id") }
                val code = node.optString("code").ifBlank { node.optString("shortcode") }.ifBlank {
                    runCatching { LinkParser.shortcodeFromMediaId(pk.substringBefore('_')) }.getOrDefault("")
                }
                if (!seenMedia.add(pk.ifBlank { code })) continue
                val post = if (node.optBoolean("__aumakua_summary")) {
                    if (code.isBlank()) throw AppError.PublicAccessBlocked("public-summary-code")
                    publicClient.post(code, LinkParser.Parsed.Post.Kind.P)
                } else EmbedResolver.nodeToPost(node, LinkParser.permalink(code, LinkParser.Parsed.Post.Kind.P),
                    code, LinkParser.Parsed.Post.Kind.P)
                out.add(remember(post))
                if (out.size >= limit || (stopAt != null && (pk.substringBefore('_') == stopAt.substringBefore('_') || code == stopAt))) return out
            }
            if (!json.optBoolean("more_available")) break
            cursor = nextCursor(json, seenCursors)
        } while (true)
        return out
    }

    /** Full info for a single media id (multiple quality variants). */
    fun mediaInfo(mediaId: String): PostInfo {
        val owner = mediaOwners[mediaId] ?: mediaOwners[mediaId.substringBefore('_')]
        val authenticated = owner?.let { mediaAccess(profileByUsername(it)) } ?: false
        val path = "/api/v1/media/$mediaId/info/"
        val json = if (authenticated) getJson("https://i.instagram.com$path", web = false) else publicClient.publicJson(path)
        val items = json.optJSONArray("items")
        val node = items?.optJSONObject(0) ?: json.optJSONObject("items") ?: throw AppError.NotFound
        val pk = node.optString("pk").ifBlank { node.optString("id") }
        val code = runCatching { LinkParser.shortcodeFromMediaId(pk) }.getOrDefault("")
        val ownerUsername = node.optJSONObject("user")?.optString("username") ?: ""
        val permalink = if (code.isNotEmpty()) {
            LinkParser.permalink(
                code,
                if (node.optString("media_type") == "2") {
                    LinkParser.Parsed.Post.Kind.REEL
                } else {
                    LinkParser.Parsed.Post.Kind.P
                },
            )
        } else {
            ""
        }
        return EmbedResolver.nodeToPost(
            n = node,
            permalink = permalink,
            code = code,
            kind = LinkParser.Parsed.Post.Kind.P,
        ).let { p -> if (p.ownerUsername.isBlank()) p.copy(ownerUsername = ownerUsername) else p }
    }

    /** When a private permalink hides its owner from guests, ask for the username.
     * Resolve inside that verified private user's feed, never send an arbitrary global
     * media ID with account cookies based only on an untrusted username hint. */
    fun privatePostByCode(username: String, code: String, kind: LinkParser.Parsed.Post.Kind): PostInfo =
        privatePostByCode(username, code, kind, profileCoauthorConfirmed = false)

    private fun privatePostByCode(username: String, code: String, kind: LinkParser.Parsed.Post.Kind,
                                  profileCoauthorConfirmed: Boolean): PostInfo {
        val profile = profileByUsername(username)
        if (!privateAccess(profile)) {
            val knownOwner = mediaOwners[code] ?: publicClient.postOwnerHint(code)
            val client = if (publicAccountEnabled() && knownOwner?.equals(profile.username, true) == true)
                accountClient() else publicClient
            val post = if (client !== publicClient && accountGraph != null) client.accountPost(code, kind) else client.post(code, kind)
            if (post.ownerUsername.isNotBlank() && !post.isOwnedOrCollaboratedBy(profile.username) && !profileCoauthorConfirmed)
                throw AppError.PublicAccessBlocked("public-post-owner-mismatch")
            val collaborators = (post.collaborators + if (profileCoauthorConfirmed) listOf(profile.username) else emptyList())
                .distinctBy { it.lowercase(java.util.Locale.ROOT) }
            return remember(post.copy(ownerUsername = profile.username,
                ownerUrl = "https://www.instagram.com/${profile.username}/", collaborators = collaborators))
        }
        val posts = mobileFeedPosts(profile.id, Int.MAX_VALUE, profile.username, stopAt = code, authenticated = true)
        val post = posts.firstOrNull { it.shortcode == code } ?: throw AppError.NotFound
        if (post.ownerUsername.isNotBlank() && !post.isOwnedOrCollaboratedBy(profile.username) && !profileCoauthorConfirmed)
            throw AppError.PublicAccessBlocked("private-feed-owner-mismatch")
        val collaborators = (post.collaborators + if (profileCoauthorConfirmed) listOf(profile.username) else emptyList())
            .distinctBy { it.lowercase(java.util.Locale.ROOT) }
        return remember(post.copy(ownerUsername = profile.username, ownerUrl = "https://www.instagram.com/${profile.username}/",
            collaborators = collaborators, permalink = LinkParser.permalink(code, kind)))
    }

    /** Resolves a post by code using the authenticated path (private posts). */
    fun postByCode(code: String, kind: LinkParser.Parsed.Post.Kind): PostInfo {
        if (publicAccountEnabled() && accountGraph != null) return remember(accountClient().accountPost(code, kind))
        val mediaId = LinkParser.mediaIdFromShortcode(code)
        val owner = mediaOwners[code] ?: publicClient.postOwnerHint(code)
        if (owner != null) return privatePostByCode(owner, code, kind)
        val post = mediaInfo(mediaId)
        return remember(post).copy(permalink = LinkParser.permalink(code, kind))
    }

    // ------------------------------------------------------------------
    // Stories & highlights
    // ------------------------------------------------------------------

    data class StoryItem(
        val mediaId: String,
        val takenAt: Long?,
        val isVideo: Boolean,
        val imageUrl: String?,
        val videoUrl: String?,
        val expiry: Long?,
        /** Local provider identity; never an Instagram media ID. */
        val providerKey: String? = null,
        /** Text supplied by the provider, never inferred from image pixels. */
        val caption: String? = null,
        /** Native coauthor identities supplied by Instagram, separate from text/tag stickers. */
        val collaborators: List<String> = emptyList(),
    )

    private fun anonymousCollections() = publicCollections?.invoke() ?: PublicCollectionRouter(StoryNavigation(profileLookup = {
        publicClient.cachedProfile(it) ?: publicClient.profileMetadata(it)
    }))

    private fun useGuestCollections(username: String): Boolean {
        if (!session.isLoggedIn()) return true
        if (publicAccountEnabled()) return false
        // Public opt-in is unrelated to following/own-private permission. Preserve
        // that separate route when independent metadata explicitly says private.
        val profile = publicClient.profileMetadata(username)
        return !profile.privacyKnown || !profile.isPrivate
    }

    fun activeStories(username: String): List<StoryItem> {
        // Anonymous public viewer has its own backend. Never pass account cookies,
        // and never use it as a fallback after an authenticated privacy/refusal check.
        if (useGuestCollections(username)) return anonymousCollections().stories(username)
        val profile = profileByUsername(username)
        val authenticated = privateAccess(profile)
        val json = (if (authenticated) accountClient() else webClient()).storyReels(profile.id)
        if (!json.has("reel")) throw AppError.PublicAccessBlocked("story-payload")
        val reel = json.optJSONObject("reel") ?: return emptyList()
        return parseStoryItems(reel)
    }

    private val searchCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<InstagramDiscovery.User>>>()
    fun searchUsers(query: String): List<InstagramDiscovery.User> {
        val clean = AccountSearch.normalize(query)
        if (clean.length < 2) return emptyList()
        val cacheKey = "${session.userId()}:$clean"
        searchCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.first < 120_000L }?.let { return it.second }
        val encoded = java.net.URLEncoder.encode(clean, "UTF-8")
        // Source-reviewed web search contract (instagrapi 1cfc2879, FbSearchMixin.web_search_users).
        // Resolve current runtime Relay params when available; never probe alternate endpoints after refusal.
        if (!session.isLoggedIn()) return publicClient.searchUsers(clean).also {
            searchCache[cacheKey] = System.currentTimeMillis() to it
        }
        val root = if (accountGraph != null) {
            session.assertRequestsAllowed()
            accountGraph.invoke("27706427925724183", "PolarisSearchBoxRefetchableQuery", JSONObject()
                .put("data", JSONObject().put("context", "blended").put("include_reel", "true")
                    .put("query", clean).put("rank_token", "").put("search_session_id", java.util.UUID.randomUUID().toString())
                    .put("search_surface", "web_top_search")).put("hasQuery", true), "https://www.instagram.com/explore/")
        } else getJson("https://www.instagram.com/api/v1/web/search/topsearch/?context=blended&query=$encoded&include_reel=false")
        return InstagramDiscovery.search(root).also {
            if (searchCache.size > 100) searchCache.clear()
            searchCache[cacheKey] = System.currentTimeMillis() to it
        }
    }

    fun followingStoryTray(): List<InstagramDiscovery.Reel> {
        requireSession()
        val root = accountRead?.invoke("/api/v1/feed/reels_tray/")
            ?: getJson("https://www.instagram.com/api/v1/feed/reels_tray/")
        return InstagramDiscovery.tray(root)
    }

    /** Server enforces the signed-in account's access; no public-profile privacy inference. */
    fun followedStories(userId: String, username: String): List<StoryItem> {
        requireSession()
        require(userId.matches(Regex("[1-9][0-9]{0,23}")))
        require(LinkParser.looksLikeUsername(username) == username)
        // Tray already gives the authoritative owner. Do not re-resolve a known
        // followed owner through public metadata or route this back to guest mode.
        val reel = accountClient().storyReels(userId).optJSONObject("reel") ?: return emptyList()
        InstagramWebMedia.requireOwner(reel, userId)
        return parseStoryItems(reel)
    }

    private fun parseStoryItems(reel: JSONObject): List<StoryItem> {
        val items = reel.optJSONArray("items") ?: throw AppError.PublicAccessBlocked("story-items-missing")
        val out = mutableListOf<StoryItem>()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val pk = it.optString("pk").ifBlank { it.optString("id") }
            val isVideo = it.optString("media_type") == "2"
            val image = BestImage.from(it)
            val video = if (isVideo) it.optJSONArray("video_versions")?.let { versions ->
                (0 until versions.length()).mapNotNull { index -> versions.optJSONObject(index) }
                    .filter { version -> version.optString("url").startsWith("https://") }
                    .maxByOrNull { version -> version.optLong("width").coerceIn(0, 100_000) * version.optLong("height").coerceIn(0, 100_000) }
                    ?.getString("url")
            } else null
            if (pk.isBlank() || (if (isVideo) video == null else image == null))
                throw AppError.PublicAccessBlocked("story-media-rendition-missing")
            out.add(
                StoryItem(
                    mediaId = pk,
                    takenAt = if (it.has("taken_at")) it.optLong("taken_at") else null,
                    isVideo = isVideo,
                    imageUrl = image, // poster frame for both kinds
                    videoUrl = video,
                    expiry = if (it.has("expiring_at")) it.optLong("expiring_at") * 1000 else null,
                    caption = StoryText.from(it),
                    collaborators = StoryText.collaborators(it),
                ),
            )
        }
        return out
    }

    data class Highlight(val id: String, val title: String, val coverUrl: String?, val mediaCount: Int)

    fun exactStory(username: String, id: String): StoryItem {
        if (useGuestCollections(username)) return anonymousCollections().story(username, id)
        return activeStories(username).firstOrNull { LinkParser.sameMediaId(it.mediaId, id) }
            ?: throw AppError.ExpiredStory
    }

    fun highlights(username: String): List<Highlight> {
        if (useGuestCollections(username)) {
            val highlights = anonymousCollections().highlights(username)
            if (highlightOwners.size > 4096) highlightOwners.clear()
            highlights.forEach { highlightOwners[it.id] = username }
            return highlights
        }
        val profile = profileByUsername(username)
        val authenticated = privateAccess(profile)
        val json = (if (authenticated) accountClient() else webClient()).highlightTray(profile.id)
        val items = json.optJSONArray("tray") ?: json.optJSONArray("items")
            ?: throw AppError.PublicAccessBlocked("highlight-tray-payload")
        val out = mutableListOf<Highlight>()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val id = it.optString("id").substringAfter("highlight:").substringAfter(":")
            if (highlightOwners.size > 4096) highlightOwners.clear()
            highlightOwners[id] = profile.username
            out.add(
                Highlight(
                    id = id,
                    title = it.optString("title").ifBlank { it.optJSONObject("title")?.optString("text") ?: "" },
                    coverUrl = it.optJSONObject("cover_media")?.optJSONObject("cropped_image_version")?.optString("url")
                        ?: it.optJSONObject("cover_media")?.optString("thumbnail_src")?.takeIf { url -> url.startsWith("http") }
                        ?: it.optJSONObject("cover_media")?.optJSONObject("thumbnail_src")
                        ?.optString("url")
                        ?: it.optJSONObject("cover_media")?.optString("thumbnail_url"),
                    mediaCount = it.optInt("media_count", 0),
                ),
            )
        }
        return out
    }

    fun highlightMedia(highlightId: String, ownerHint: String? = null, usernameHint: String? = null): List<PostInfo> {
        if (!highlightId.matches(Regex("[0-9]+"))) throw AppError.InvalidLink("highlight-id")
        if (ownerHint != null && !ownerHint.matches(Regex("[0-9]{1,24}"))) throw AppError.InvalidLink("highlight-owner-id")
        if (usernameHint != null && LinkParser.looksLikeUsername(usernameHint) != usernameHint)
            throw AppError.InvalidLink("highlight-username")
        val knownOwner = usernameHint ?: highlightOwners[highlightId]
        if (!session.isLoggedIn() || !publicAccountEnabled() && (knownOwner == null || useGuestCollections(knownOwner))) {
            val provider = anonymousCollections()
            val (username, items) = if (knownOwner != null)
                knownOwner to provider.highlightForUser(knownOwner, highlightId)
                else "" to StoryNavigation().highlight(highlightId)
            // ownerHint is only URL metadata, not account permission or verified attribution.
            // Request the exact collection; never replace it with a different tray entry.
            return items.map { item -> storyAsPost(username, item).copy(type = PostType.HIGHLIGHT,
                ownerUrl = username.takeIf { it.isNotBlank() }?.let { "https://www.instagram.com/$it/" }.orEmpty(),
                permalink = "https://www.instagram.com/stories/highlights/$highlightId/") }
        }
        // A URL suffix is only a lookup hint, never permission. Resolve the profile,
        // then run the same private/following and account-consent gates as the browser.
        var profile = knownOwner?.let(::profileByUsername) ?: ownerHint?.let(::profileById)
        if (ownerHint != null && profile?.id != ownerHint)
            throw AppError.PublicAccessBlocked("highlight-owner-hint-mismatch")
        // Canonical /stories/highlights/<id>/ links have no owner suffix. Ask
        // the opted-in browser for this exact reel, then verify the returned
        // owner before exposing any item. A missing URL hint is not a denial.
        val prefetched = if (profile == null && publicAccountEnabled()) {
            val served = accountClient().reelMedia("highlight:$highlightId") ?: throw AppError.NotFound
            val ownerId = served.optJSONObject("user")?.let(ProfileParser::identity)
                ?: served.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("user")?.let(ProfileParser::identity)
            if (ownerId.isNullOrBlank()) throw AppError.PublicAccessBlocked("highlight-owner-missing")
            profile = profileById(ownerId)
            InstagramWebMedia.requireOwner(served, profile!!.id)
            served
        } else null
        val authenticated = profile?.let(::mediaAccess) ?: false
        val client = if (authenticated) accountClient() else webClient()
        val reel = prefetched ?: client.reelMedia("highlight:$highlightId") ?: throw AppError.NotFound
        if (profile != null) {
            val returnedOwner = reel.optJSONObject("user")?.let(ProfileParser::identity)
            if (!returnedOwner.isNullOrBlank() && returnedOwner != profile!!.id)
                throw AppError.PublicAccessBlocked("highlight-owner-mismatch")
            highlightOwners[highlightId] = profile!!.username
        }
        if (ownerHint != null) InstagramWebMedia.requireOwner(reel, ownerHint)
        val items = reel.optJSONArray("items") ?: throw AppError.Unknown("Missing highlight media")
        val out = mutableListOf<PostInfo>()
        for (i in 0 until items.length()) {
            val node = items.getJSONObject(i)
            val pk = node.optString("pk").ifBlank { node.optString("id") }
            out.add(
                EmbedResolver.nodeToPost(
                    n = node,
                    permalink = "",
                    code = "",
                    kind = LinkParser.Parsed.Post.Kind.P,
                ).copy(type = PostType.HIGHLIGHT, mediaId = pk,
                    permalink = "https://www.instagram.com/stories/highlights/$highlightId/?story_media_id=" +
                        pk.substringBefore('_') + (profile?.id?.let { "_$it" } ?: "")),
            )
        }
        return out
    }

    /** Converts [StoryItem] into downloadable [PostInfo] objects. */
    fun storyAsPost(username: String, story: StoryItem): PostInfo {
        val variants = story.videoUrl?.let {
            listOf(VideoVariant(it, 0, 0, null))
        } ?: emptyList()
        val item = MediaItem(
            index = 1,
            isVideo = story.isVideo,
            imageUrl = story.imageUrl,
            videoVariants = variants,
            mediaId = story.mediaId,
        )
        return PostInfo(
            mediaId = story.mediaId,
            shortcode = null,
            permalink = if (story.providerKey != null)
                "https://www.instagram.com/stories/$username/#aumakua_public_story=${story.providerKey}"
                else "https://www.instagram.com/stories/$username/${story.mediaId.substringBefore('_')}/",
            type = PostType.STORY,
            caption = story.caption,
            takenAt = story.takenAt,
            receivedAt = System.currentTimeMillis(),
            ownerUsername = username,
            ownerUrl = "https://www.instagram.com/$username/",
            likeCount = null,
            commentCount = null,
            viewCount = null,
            location = null,
            taggedUsers = emptyList(),
            hashtags = emptyList(),
            items = listOf(item),
            collaborators = story.collaborators,
            thumbUrl = story.imageUrl,
        )
    }

    data class SavedCollection(val id: String, val name: String, val count: Int, val cover: String? = null)

    fun savedCollections(): List<SavedCollection> {
        val result = mutableListOf(SavedCollection("all", "All saved", 0))
        var cursor: String? = null
        val seen = mutableSetOf<String>()
        do {
            val suffix = cursor?.let { "&max_id=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
            val path = "/api/v1/collections/list/?collection_types=%5B%22ALL_MEDIA_AUTO_COLLECTION%22%2C%22MEDIA%22%5D&include_public_only=0&get_cover_media_lists=true$suffix"
            requireSession()
            val json = accountRead?.invoke(path) ?: getJson("https://i.instagram.com$path", web = false)
            val items = json.optJSONArray("items") ?: throw AppError.Unknown("Missing saved collections")
            for (index in 0 until items.length()) {
                val item = items.getJSONObject(index)
                if (item.optString("collection_type") == "ALL_MEDIA_AUTO_COLLECTION") continue
                val id = item.optString("collection_id")
                if (id.isNotBlank() && result.none { it.id == id }) result.add(SavedCollection(
                    id, item.optString("collection_name").takeUnless { it.isBlank() || it == "null" } ?: id,
                    item.optInt("collection_media_count"),
                    item.optJSONArray("cover_media_list")?.optJSONObject(0)?.let { BestImage.from(it) }
                        ?: item.optJSONObject("cover_media")?.let { BestImage.from(it) }))
            }
            if (!json.optBoolean("more_available")) break
            cursor = nextCursor(json, seen)
        } while (true)
        return result
    }

    fun collectionPosts(id: String): List<PostInfo> {
        val result = mutableListOf<PostInfo>()
        val seenMedia = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val suffix = cursor?.let { "&max_id=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
            require(id == "all" || id.matches(Regex("[0-9]+"))) { "Invalid saved collection identity" }
            val path = if (id == "all") "feed/saved/posts/" else "feed/collection/${java.net.URLEncoder.encode(id, "UTF-8")}/" + if (accountRead != null) "posts/" else ""
            requireSession()
            val readPath = "/api/v1/$path?count=50&include_igtv_preview=false$suffix"
            val json = accountRead?.invoke(readPath) ?: getJson("https://i.instagram.com$readPath", web = false)
            val items = json.optJSONArray("items") ?: throw AppError.Unknown("Missing collection items")
            for (index in 0 until items.length()) {
                val wrapper = items.getJSONObject(index)
                val node = wrapper.optJSONObject("media") ?: wrapper
                val pk = node.optString("pk").ifBlank { node.optString("id") }
                val code = node.optString("code").ifBlank {
                    LinkParser.shortcodeFromMediaId(pk.substringBefore('_'))
                }
                if (pk.isBlank() || !seenMedia.add(pk.substringBefore('_'))) continue
                result.add(EmbedResolver.nodeToPost(node, LinkParser.permalink(code, LinkParser.Parsed.Post.Kind.P),
                    code, LinkParser.Parsed.Post.Kind.P))
            }
            if (!json.optBoolean("more_available")) break
            cursor = nextCursor(json, seenCursors)
        } while (true)
        return result
    }

    private fun nextCursor(json: JSONObject, seen: MutableSet<String>): String =
        InstagramPagination.next(json, seen)

    /** Only notes visible in the signed-in account's Direct tray; never arbitrary public notes. */
    fun visibleNoteSnapshot(userId: String): String {
        val variables = JSONObject("""{
            "should_fetch_friend_map_user":true,"should_fetch_friend_map_entrypoint":false,
            "should_fetch_comment_info":false,"request":{"include_quicksnap_pog":false,
            "include_friend_map_pog":false,"inbox_tray_item_ids_on_client":[]},
            "is_saved_media_on_map_enabled":false,"is_location_likes_v2_enabled":true
        }""")
        val headers = authHeaders(false) + mapOf("X-FB-Friendly-Name" to "InboxTrayRequest",
            "X-Root-Field-Name" to "xdt_get_inbox_tray_items",
            "X-Client-Doc-Id" to "26838444193647008103482058049")
        val body = Http.postForm("https://i.instagram.com/graphql/query", headers, mapOf(
            "method" to "post", "pretty" to "false", "format" to "json", "server_timestamps" to "true",
            "locale" to "user", "fb_api_req_friendly_name" to "InboxTrayRequest",
            "enable_canonical_naming" to "true", "enable_canonical_variable_overrides" to "true",
            "enable_canonical_naming_ambiguous_type_prefixing" to "true",
            "variables" to variables.toString(), "client_doc_id" to "26838444193647008103482058049",
        )).use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val error = AppError.fromHttp(response.code, text)
                session.recordRefusal(error, response.header("Retry-After")?.toLongOrNull())
                throw error
            }
            text
        }
        return NotesParser.snapshot(JSONObject(body), userId)
    }
}
