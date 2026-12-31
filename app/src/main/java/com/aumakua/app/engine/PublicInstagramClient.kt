package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.FormBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Anonymous by default. An explicitly constructed account client has its own context and
 * a strict Instagram credential-origin gate; it is never an automatic guest fallback. */
class PublicInstagramClient(
    private val client: OkHttpClient = guestClient(),
    private val web: String = "https://www.instagram.com",
    private val mobile: String = "https://i.instagram.com",
    private val account: com.aumakua.app.data.session.SessionStore? = null,
    private val accountRequest: (Request) -> okhttp3.Response = Http::execute,
    private val accountGraph: ((String, String?, JSONObject, String) -> JSONObject)? = null,
    private val accountRead: ((String) -> JSONObject)? = null,
    private val cooldown: RequestCooldown = RequestCooldown(),
) {
    companion object {
        fun guestClient(): OkHttpClient = Http.client.newBuilder().cookieJar(object : CookieJar {
            private val cookies = mutableListOf<Cookie>()
            @Synchronized override fun saveFromResponse(url: HttpUrl, incoming: List<Cookie>) {
                incoming.forEach { next ->
                    cookies.removeAll { old -> old.expiresAt <= System.currentTimeMillis() ||
                        old.name == next.name && old.path == next.path &&
                            (old.domain == next.domain || old.matches(url) && next.matches(url)) }
                    cookies.add(next)
                }
            }
            @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> =
                cookies.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
        }).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build()

        internal fun webActor(html: String): String? = Regex(""""IG_USER_EIMU"\s*:\s*"?([0-9]+)""")
            .find(html)?.groupValues?.get(1)

        internal fun module(html: String, name: String): JSONObject? {
            val marker = Regex("\\[\\s*\"${Regex.escape(name)}\"\\s*,\\s*\\[.*?]\\s*,\\s*(\\{)")
                .find(html) ?: return null
            return runCatching { JSONTokener(html.substring(marker.groups[1]!!.range.first)).nextValue() as? JSONObject }.getOrNull()
        }
        internal fun findObject(value: Any?, matches: (JSONObject) -> Boolean, depth: Int = 0): JSONObject? {
            if (depth > 80) return null
            when (value) {
                is JSONObject -> {
                    if (matches(value)) return value
                    val keys = value.keys()
                    while (keys.hasNext()) findObject(value.opt(keys.next()), matches, depth + 1)?.let { return it }
                }
                is JSONArray -> for (i in 0 until value.length()) findObject(value.opt(i), matches, depth + 1)?.let { return it }
            }
            return null
        }
    }
    private val refused = mutableMapOf<String, Long>()
    private fun requestKey(path: String, stage: String, values: Map<String, String>?): String =
        "$stage:$path:${values?.toSortedMap()}"
    private var context = ""
    private var operationsScanned = false
    private val operations = mutableMapOf<String, String>()
    private val bundleClient by lazy { client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .authenticator(okhttp3.Authenticator.NONE).followRedirects(false).followSslRedirects(false)
        .callTimeout(3, java.util.concurrent.TimeUnit.SECONDS).build() }

    private fun operationId(friendly: String?, fallback: String): String {
        if (friendly == null) return fallback
        operations[friendly]?.let { return it }
        if (!operationsScanned && context.isNotBlank()) {
            operationsScanned = true
            operations.putAll(InstagramOperations.ids(context))
            // This is metadata discovery, not a retry after an API refusal. CDN calls
            // carry neither session cookies nor page tokens; failed scans keep the pinned id.
            for (url in InstagramOperations.bundles(context)) {
                try {
                    bundleClient.newCall(Request.Builder().url(url).header("User-Agent", Http.WEB_USER_AGENT).build())
                        .execute().use { response ->
                            if (!response.isSuccessful) return@use
                            val source = response.body?.source() ?: return@use
                            if (source.request(2L * 1024 * 1024 + 1)) return@use
                            operations.putAll(InstagramOperations.ids(source.readUtf8()))
                        }
                } catch (_: java.io.IOException) { /* bounded optional metadata */ }
                if (operations.containsKey(friendly)) break
            }
        }
        return operations[friendly] ?: fallback
    }
    private var referer = "$web/"

    private fun headers(mobileRequest: Boolean = false): Map<String, String> = buildMap {
        account?.let { store ->
            store.assertRequestsAllowed()
            val saved = store.get() ?: throw AppError.LoginRequired
            put("Cookie", saved.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            saved.cookies["csrftoken"]?.let { put("X-CSRFToken", it) }
        }
        put("User-Agent", if (mobileRequest) Http.MOBILE_USER_AGENT else account?.get()?.webUserAgent ?: Http.WEB_USER_AGENT)
        put("Accept", "*/*")
        put("Accept-Language", "en-US,en;q=0.9")
        put("Referer", referer)
        put("X-IG-App-ID", if (mobileRequest) Http.MOBILE_APP_ID else Http.WEB_APP_ID)
        put("X-ASBD-ID", "129477")
        put("X-Requested-With", "XMLHttpRequest")
        put("Sec-Fetch-Site", "same-origin")
        put("Sec-Fetch-Mode", "cors")
        put("Sec-Fetch-Dest", "empty")
        module(context, "LSD")?.optString("token")?.takeIf { it.isNotBlank() }?.let { put("X-FB-LSD", it) }
        val cookie = client.cookieJar.loadForRequest(web.toHttpUrl())
            .firstOrNull { it.name == "csrftoken" }?.value
        val csrf = cookie ?: module(context, "InstagramSecurityConfig")?.optString("csrf_token")
        if (account == null) csrf?.takeIf { it.isNotBlank() }?.let { put("X-CSRFToken", it) }
    }
    private fun request(path: String, stage: String, values: Map<String, String>? = null, isMobile: Boolean = false): String {
        if (cooldown.remainingMillis() > 0) throw AppError.RateLimited
        val key = requestKey(path, stage, values)
        if (System.currentTimeMillis() < (refused[key] ?: 0L))
            throw AppError.PublicAccessBlocked("$stage-endpoint-cooldown")
        val url = (if (isMobile) mobile else web) + path
        val request = Request.Builder().url(url)
        headers(isMobile).forEach { (key, value) -> request.header(key, value) }
        if (stage == "guest-bootstrap") {
            request.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Sec-Fetch-Site", "none").header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Dest", "document").header("Upgrade-Insecure-Requests", "1")
                .removeHeader("X-Requested-With").removeHeader("X-FB-LSD")
                .removeHeader("X-CSRFToken").removeHeader("X-ASBD-ID")
        }
        if (values != null) request.header("Origin", web).post(FormBody.Builder().apply { values.forEach { (key, value) -> add(key, value) } }.build())
        val built = request.build()
        if (account != null && !Http.canSendSessionCookies(built.url))
            throw AppError.InvalidLink("account-credential-origin")
        return (if (account == null) client.newCall(built).execute() else accountRequest(built)).use { response ->
            if (account != null && (response.code == 401 || response.code in 300..399)) {
                account.recordRefusal(AppError.LoginRequired)
                throw AppError.LoginRequired
            }
            if (response.code == 429) {
                cooldown.record(response.header("Retry-After"))
                account?.recordRefusal(AppError.RateLimited, cooldown.remainingMillis() / 1000 + 1)
                throw AppError.RateLimited
            }
            if (response.code == 401 || response.code == 403 || response.request.url.encodedPath.startsWith("/accounts/login")) {
                refused[key] = System.currentTimeMillis() + 60_000
                // Scope refusals to the exact endpoint and variables, not the whole client.
                // Keep an earlier real 429 cooldown intact.
                throw AppError.PublicAccessBlocked("$stage-http-${response.code}")
            }
            val path = response.request.url.encodedPath
            if (path.startsWith("/challenge") || path.startsWith("/accounts/consent") || path.startsWith("/accounts/suspended")) {
                account?.recordRefusal(AppError.Challenge)
                if (account != null) throw AppError.Challenge
                throw AppError.PublicAccessBlocked("$stage-restricted-page")
            }
            val body = response.body?.source()?.let { source ->
                val limit = 20L * 1024 * 1024
                if (source.request(limit + 1)) throw AppError.PublicAccessBlocked("$stage-response-size")
                source.readUtf8()
            }.orEmpty()
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, body)
            body
        }
    }
    @Synchronized fun prepare(path: String): String {
        referer = web + path
        val html = request(path, "guest-bootstrap")
        context = html
        operationsScanned = false
        operations.clear()
        // Some guest cookies are delivered as bootstrap config rather than Set-Cookie.
        val config = module(html, "InstagramSecurityConfig")
        val site = module(html, "PolarisSiteData")
        val origin = web.toHttpUrl()
        val values = mapOf("csrftoken" to config?.optString("csrf_token"),
            "ig_did" to site?.optString("device_id"), "mid" to site?.optString("machine_id"))
        client.cookieJar.saveFromResponse(origin, values.mapNotNull { (name, value) ->
            value?.takeIf { it.isNotBlank() && it != "null" &&
                client.cookieJar.loadForRequest(origin).none { existing -> existing.name == name } }?.let {
                Cookie.Builder().name(name).value(it).hostOnlyDomain(origin.host).path("/").build()
            }
        })
        return html
    }
    private fun json(path: String, stage: String, values: Map<String, String>? = null, isMobile: Boolean = false): JSONObject {
        val body = request(path, stage, values, isMobile).removePrefix("for (;;);")
        val root = runCatching { JSONObject(body) }.getOrElse { throw AppError.PublicAccessBlocked(stage) }
        val errors = root.optJSONArray("errors")
        if (InstagramRefusal.isRateLimited(root)) {
            account?.recordRefusal(AppError.RateLimited)
            cooldown.record(null)
            throw AppError.RateLimited
        }
        if (root.optString("status") == "fail" || errors != null && errors.length() > 0 && !InstagramProfileFeed.onlyOptionalLocationErrors(root)) {
            if (account != null) {
                val reason = root.optString("message")
                val refusal = when {
                    reason.contains("challenge_required") || root.has("challenge") -> AppError.Challenge
                    reason.contains("login_required") -> AppError.LoginRequired
                    else -> null
                }
                if (refusal != null) { account.recordRefusal(refusal); throw refusal }
            }
            refused[requestKey(path, stage, values)] = System.currentTimeMillis() + 60_000
            throw AppError.PublicAccessBlocked(stage)
        }
        return root
    }
    private fun graph(id: String, friendly: String?, variables: JSONObject, webApi: Boolean = false): JSONObject {
        if (account != null && accountGraph != null) {
            account.assertRequestsAllowed()
            return accountGraph.invoke(id, friendly, variables, referer)
        }
        if (account != null && context.isBlank()) prepare("/")
        val values = mutableMapOf("doc_id" to operationId(friendly, id), "variables" to variables.toString(),
            "fb_api_caller_class" to "RelayModern",
            "server_timestamps" to "true")
        if (webApi) webActor(context)?.let { values["av"] = it }
        account?.let { store ->
            store.assertRequestsAllowed()
            store.get() ?: throw AppError.LoginRequired
            val token = module(context, "DTSGInitialData")?.optString("token")
                ?.takeIf { it.isNotBlank() && it != "null" } ?: throw AppError.LoginRequired
            values["fb_dtsg"] = token
            // IG_USER_EIMU is the web actor, NOT ds_user_id / numeric profile pk.
            values["av"] = webActor(context) ?: throw AppError.PublicAccessBlocked("account-web-actor-missing")
        }
        if (friendly != null) values["fb_api_req_friendly_name"] = friendly
        module(context, "LSD")?.optString("token")?.takeIf { it.isNotBlank() }?.let { values["lsd"] = it }
        module(context, "SiteData")?.let { site ->
            for (key in listOf("__spin_r", "__spin_b", "__spin_t")) if (site.has(key)) values[key] = site.optString(key)
            if (site.has("hsi")) values["__hsi"] = site.optString("hsi")
        }
        return json(if (webApi) "/api/graphql" else "/graphql/query", friendly ?: "public-profile-graphql", values)
    }
    private data class PageFeed(val relayId: String, val timeline: JSONObject?, val username: String)
    private val pageFeeds = object : LinkedHashMap<String, PageFeed>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PageFeed>): Boolean = size > 32
    }
    private val recentPages = RecentJsonPages()
    @Synchronized fun invalidateProfile(username: String?) {
        recentPages.clear()
        refused.clear()
        if (username == null) { profileCache.clear(); pageFeeds.clear() }
        else { profileCache.remove(username.lowercase()); pageFeeds.clear() }
        // Do not reset an actual 429 or account challenge on refresh.
    }

    private val profileCache = object : LinkedHashMap<String, Pair<Long, SessionApi.Profile>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, SessionApi.Profile>>): Boolean = size > 32
    }

    @Synchronized fun cachedProfile(username: String): SessionApi.Profile? = profileCache[username]?.takeIf {
        System.currentTimeMillis() - it.first < if (it.second.isPrivate) 30_000L else 300_000L
    }?.second

    @Synchronized fun searchUsers(query: String): List<InstagramDiscovery.User> {
        // Preserve the user-entered exact handle before NFKC/ranking removes separators.
        // Dots and underscores are identity characters for profile fallback, not spaces.
        val exactUsername = LinkParser.looksLikeUsername(query.trim().removePrefix("@"))
        val clean = AccountSearch.normalize(query)
        if (clean.length < 2) return emptyList()
        check(account == null) { "Guest discovery must not receive account credentials" }
        try {
            if (context.isBlank()) prepare("/explore/")
            referer = "$web/explore/"
            // Same reviewed web contract as signed-in search, not the retired REST route.
            val variables = JSONObject().put("data", JSONObject().put("context", "blended")
                .put("include_reel", "true").put("query", clean).put("rank_token", "")
                .put("search_session_id", java.util.UUID.randomUUID().toString())
                .put("search_surface", "web_top_search")).put("hasQuery", true)
            return InstagramDiscovery.search(graph("27706427925724183", "PolarisSearchBoxRefetchableQuery", variables, webApi = true))
        } catch (e: AppError.PublicAccessBlocked) {
            // Search-index availability and public profile HTML availability differ.
            // A verified exact-username result is useful; never invent fuzzy matches,
            // borrow account cookies, or retry a rate-limit/challenge as another request.
            val username = exactUsername ?: throw e
            val profile = try { profileMetadata(username) }
                catch (rate: AppError.RateLimited) { throw rate }
                catch (_: AppError) { throw e }
            return listOf(InstagramDiscovery.User(profile.id, profile.username, profile.fullName.orEmpty(),
                profile.avatarUrl, profile.followerCount))
        }
    }

    @Synchronized fun profileMetadata(username: String): SessionApi.Profile {
        require(LinkParser.looksLikeUsername(username) == username)
        referer = "$web/$username/"
        account?.let { it.assertRequestsAllowed(); if (!it.isLoggedIn()) throw AppError.LoginRequired }
        val now = System.currentTimeMillis()
        profileCache[username]?.takeIf { now - it.first < if (it.second.isPrivate) 30_000L else 300_000L }?.let { return it.second }
        if (account != null && accountGraph != null) {
            val variables = JSONObject().put("data", JSONObject().put("context", "blended").put("query", username)
                .put("include_reel", "true").put("rank_token", "").put("search_session_id", java.util.UUID.randomUUID().toString())
                .put("search_surface", "web_top_search")).put("hasQuery", true)
            val root = graph("27706427925724183", "PolarisSearchBoxRefetchableQuery", variables, webApi = true)
            val users = InstagramDiscovery.users(root)
            val identity = users.firstOrNull { it.username.equals(username, true) } ?: throw AppError.NotFound
            val rawUsers = root.optJSONObject("data")?.optJSONObject("xdt_api__v1__fbsearch__topsearch_connection")?.optJSONArray("users")
            val raw = rawUsers?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let { row -> row.optJSONObject("user") ?: row } }
                .firstOrNull { it.optString("username").equals(username, true) } }
            val profile = if (raw?.opt("is_private") is Boolean) ProfileParser.parse(raw!!, username) else profileIdentity(identity.id)
            if (!profile.username.equals(username, true)) throw AppError.PublicAccessBlocked("browser-profile-search-mismatch")
            return profile.also { profileCache[username] = now to it }

        }
        val html = try { prepare("/$username/") } catch (e: AppError) {
            if (e is AppError.RateLimited) throw e else ""
        }
        val served = PublicProfileHtml.parse(html, username)
        if (served != null && served.id.isNotBlank() && served.privacyKnown && !served.isPrivate) {
            (PublicProfileHtml.pageReference(html, username) ?: PublicProfileHtml.pageFeed(html, username)?.first)?.let { relayId ->
                pageFeeds[served.id] = PageFeed(relayId, PublicProfileHtml.pageFeed(html, username)?.second, username)
            }
        }
        // A complete public HTML payload avoids a second, more restricted API request.
        if (served != null && served.privacyKnown) {
            profileCache[username] = now to served
            return served
        }
        if (account != null) {
            val root = json("/api/v1/web/search/topsearch/?context=blended&query=$username&include_reel=false", "account-profile-identity")
            val users = root.optJSONArray("users") ?: throw AppError.PublicAccessBlocked("account-profile-search-payload")
            val user = (0 until users.length()).mapNotNull { users.optJSONObject(it)?.optJSONObject("user") }
                .firstOrNull { it.optString("username").equals(username, true) }
                ?: throw AppError.NotFound
            // Search is an identity hint, not guaranteed to contain privacy metadata.
            // Resolve omitted privacy through the current account profile operation;
            // never infer public access from a missing Boolean.
            val profile = if (user.opt("is_private") is Boolean) ProfileParser.parse(user, username)
                else profileIdentity(ProfileParser.identity(user).takeIf { it.isNotBlank() }
                    ?: throw AppError.PublicAccessBlocked("browser-profile-search-identity"))
            if (!profile.username.equals(username, true)) throw AppError.PublicAccessBlocked("browser-profile-search-mismatch")
            return profile.also { profileCache[username] = now to it }
        }
        val resolved = try { ProfileParser.parse(profile(username, bootstrap = false), username) }
            catch (e: Exception) {
                // A later endpoint refusal cannot discard the publicly served avatar.
                served ?: throw e
            }
        profileCache[username] = now to resolved
        return resolved
    }

    @Synchronized fun profile(username: String, bootstrap: Boolean = true): JSONObject {
        require(LinkParser.looksLikeUsername(username) == username)
        if (bootstrap) try { prepare("/$username/") } catch (e: AppError) { if (e is AppError.RateLimited) throw e }
        try {
            val root = json("/api/v1/users/web_profile_info/?username=$username", "public-profile")
            findObject(root, { it.optString("username").equals(username, true) && it.has("is_private") })?.let { return it }
        } catch (e: AppError) { if (e is AppError.RateLimited) throw e }
        throw AppError.PublicAccessBlocked("public-profile-json-unavailable")
    }
    private val ownerHints = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > 256
    }
    @Synchronized fun postOwnerHint(code: String): String? = ownerHints[code]

    /** Explicitly authorized account request for the user's supplied shortcode, in-browser. */
    @Synchronized fun accountPost(code: String, kind: LinkParser.Parsed.Post.Kind): PostInfo {
        if (account == null) throw AppError.LoginRequired
        require(code.matches(Regex("[A-Za-z0-9_-]+")))
        referer = "$web/p/$code/"
        // Signed-in media uses the shortcode web-info operation, not the retired
        // logged-out root operation. Reviewed against Instaloader structures.py.
        val root = graph("27128499623469141", null,
            JSONObject().put("shortcode", code)
                .put("__relay_internal__pv__PolarisAIGMMediaWebLabelEnabledrelayprovider", false), webApi = true)
        val media = root.optJSONObject("data")?.optJSONObject("xdt_api__v1__media__shortcode__web_info")
            ?.optJSONArray("items")?.optJSONObject(0)
            ?: throw AppError.PublicAccessBlocked("account-post-items-missing")
        return EmbedResolver(this).postFromJson(media, code, kind)
            ?: throw AppError.PublicAccessBlocked("account-post-media-missing")
    }

    @Synchronized fun post(code: String, kind: LinkParser.Parsed.Post.Kind): PostInfo {
        val parser = EmbedResolver(this)
        for (path in listOf("/p/$code/", LinkParser.embedPath(code, kind))) {
            try {
                val html = prepare(path)
                parser.ownerFromHtml(html, code)?.let { ownerHints[code] = it }
                parser.postFromHtml(html, code, kind, allowOg = false)?.let { return it }
            }
            catch (e: AppError) { if (e is AppError.RateLimited) throw e }
        }
        try {
            val id = LinkParser.mediaIdFromShortcode(code)
            parser.postFromJson(json("/api/v1/media/$id/info/", "public-media-info", isMobile = true), code, kind)?.let { return it }
        } catch (e: AppError) { if (e is AppError.RateLimited) throw e }
        for ((id, name, variables) in listOf(
            Triple("8845758582119845", "PolarisPostActionLoadPostQueryQuery", JSONObject().put("shortcode", code)
                .put("fetch_tagged_user_count", JSONObject.NULL).put("hoisted_comment_id", JSONObject.NULL).put("hoisted_reply_id", JSONObject.NULL)),
            Triple("27130156389949648", "PolarisLoggedOutDesktopWWWPostRootContentQuery", JSONObject().put("media_id", LinkParser.mediaIdFromShortcode(code))),
        )) {
            try { parser.postFromJson(graph(id, name, variables), code, kind)?.let { return it } }
            catch (e: AppError) { if (e is AppError.RateLimited) throw e }
        }
        throw AppError.PublicAccessBlocked("public-media-strategies")
    }
    @Synchronized fun feed(userId: String, cursor: String?): JSONObject {
        val key = "guest:$userId:${cursor.orEmpty()}"
        recentPages.get(key)?.let { return it }
        return loadFeed(userId, cursor).also { recentPages.put(key, it) }
    }
    private fun loadFeed(userId: String, cursor: String?): JSONObject {
        val page = pageFeeds[userId]
        if (page != null) {
            val timeline = if (cursor == null && page.timeline != null) page.timeline else {
                val variables = JSONObject().put("id", page.relayId).put("after", cursor ?: JSONObject.NULL)
                    .put("before", JSONObject.NULL).put("first", 100).put("last", JSONObject.NULL)
                    .put("__relay_internal__pv__PolarisSEOIsCrawlerrelayprovider", false)
                referer = "$web/${page.username}/"
                val root = graph("28904005159232689", "PolarisLoggedOutDesktopWWWProfilePostsTabContentQuery_connection", variables, webApi = true)
                root.optJSONObject("data")?.optJSONObject("node")?.optJSONObject("polaris_ordered_timeline_connection")
                    ?: throw AppError.PublicAccessBlocked("public-page-feed-payload")
            }
            return normalizeTimeline(timeline, summaries = true)
        }
        // Legacy payloads still occur; this is a bounded fallback, never authenticated.
        val vars = JSONObject().put("id", userId).put("first", 50).put("after", cursor ?: JSONObject.NULL)
        val query = java.net.URLEncoder.encode(vars.toString(), "UTF-8")
        val root = json("/graphql/query/?query_hash=e7e2f4da4b02303f74f0841279e52d76&variables=$query", "public-feed")
        val timeline = findObject(root, { it.has("edges") && it.has("page_info") })
            ?: throw AppError.PublicAccessBlocked("public-feed-payload")
        return normalizeTimeline(timeline, summaries = false)
    }

    /** Current signed-in posts-tab query; private permission is checked by SessionApi first. */
    @Synchronized fun accountFeed(username: String, cursor: String?, ownerId: String? = null): JSONObject {
        if (account == null) throw AppError.LoginRequired
        require(LinkParser.looksLikeUsername(username) == username)
        referer = "$web/$username/"
        val variables = JSONObject().put("username", username).put("first", 100)
            .put("after", cursor ?: JSONObject.NULL).put("before", JSONObject.NULL).put("last", JSONObject.NULL)
            .put("include_multi_captions", true)
            .put("data", JSONObject().put("count", 100).put("include_reel_media_seen_timestamp", true)
                .put("include_relationship_info", true).put("latest_besties_reel_media", true).put("latest_reel_media", true))
            .put("__relay_internal__pv__PolarisMultiCaptionCarouselEnabledrelayprovider", true)
            .put("__relay_internal__pv__PolarisShortDramaEnabledrelayprovider", true)
            .put("__relay_internal__pv__PolarisSEOIsCrawlerrelayprovider", false)
            .put("__relay_internal__pv__PolarisThreadsStyleCommentsEnabledrelayprovider", false)
            .put("__relay_internal__pv__PolarisReelsRecoDebugOverlayEnabledrelayprovider", false)
        val root = graph("29104886249145907", "PolarisProfilePostsTabContentQuery_connection", variables, webApi = true)
        val timeline = root.optJSONObject("data")?.optJSONObject("xdt_api__v1__feed__user_timeline_graphql_connection")
            ?: throw AppError.PublicAccessBlocked("account-feed-connection-missing")
        return normalizeTimeline(timeline, summaries = false)
    }

    /** Reviewed against Instaloader Profile.get_reels. Independent connection/cursor,
     * not a video filter over the posts feed. Account permissions are decided upstream. */
    @Synchronized fun reels(userId: String, username: String, cursor: String?): JSONObject {
        require(userId.matches(Regex("[0-9]+")))
        require(LinkParser.looksLikeUsername(username) == username)
        referer = "$web/$username/"
        if (account == null && context.isBlank()) prepare("/$username/")
        val variables = JSONObject().put("data", JSONObject().put("target_user_id", userId)
            .put("include_feed_video", true).put("page_size", 12))
        if (cursor != null) variables.put("after", cursor).put("before", JSONObject.NULL)
            .put("first", 12).put("last", JSONObject.NULL)
        // Instaloader's Reels NodeIterator uses doc_id_graphql_query web_api=False:
        // /graphql/query, not the profile-feed /api/graphql transport.
        val root = graph("7845543455542541", "PolarisProfileReelsTabContentQuery_connection", variables, webApi = false)
        val connection = root.optJSONObject("data")?.optJSONObject("xdt_api__v1__clips__user__connection_v2")
            ?: throw AppError.PublicAccessBlocked("reels-connection-missing")
        val edges = connection.optJSONArray("edges") ?: throw AppError.PublicAccessBlocked("reels-edges-missing")
        val flattened = JSONObject(connection.toString()).put("edges", JSONArray().apply {
            for (i in 0 until edges.length()) {
                val media = edges.optJSONObject(i)?.optJSONObject("node")?.optJSONObject("media")
                    ?: throw AppError.PublicAccessBlocked("reels-media-missing")
                put(JSONObject().put("node", media))
            }
        })
        return normalizeTimeline(flattened, summaries = true)
    }

    private fun normalizeTimeline(timeline: JSONObject, summaries: Boolean): JSONObject {
        val edges = timeline.optJSONArray("edges") ?: throw AppError.PublicAccessBlocked("public-feed-edges")
        val info = timeline.optJSONObject("page_info") ?: throw AppError.PublicAccessBlocked("public-feed-page-info")
        return JSONObject().put("items", JSONArray().apply {
            for (i in 0 until edges.length()) {
                val node = edges.optJSONObject(i)?.optJSONObject("node")
                    ?: throw AppError.PublicAccessBlocked("public-feed-node")
                put(JSONObject(node.toString()).apply { if (summaries) put("__aumakua_summary", true) })
            }
        }).put("more_available", info.optBoolean("has_next_page"))
            .put("next_max_id", info.optString("end_cursor"))
    }
    /** Explicit enrichment, separate from the fast identity lookup. Never borrows account cookies. */
    @Synchronized fun enrichedProfile(profile: SessionApi.Profile): SessionApi.Profile {
        var result = profile
        var hasLargeAvatar = maxOf(profile.avatarPixels, ProfileParser.avatarResolutionHint(profile.avatarUrl.orEmpty())) >= 640L * 640
        var refusal: AppError? = null
        fun merge(user: JSONObject) {
            if (ProfileParser.identity(user) != profile.id ||
                user.optString("username").let { it.isNotBlank() && !it.equals(profile.username, true) })
                throw AppError.PublicAccessBlocked("profile-enrichment-identity")
            val candidates = JSONObject(user.toString())
            val versions = candidates.optJSONArray("hd_profile_pic_versions") ?: JSONArray()
            result.avatarUrl?.let { versions.put(JSONObject().put("url", it)
                .put("width", kotlin.math.sqrt(result.avatarPixels.toDouble()).toLong())
                .put("height", kotlin.math.sqrt(result.avatarPixels.toDouble()).toLong())) }
            candidates.put("hd_profile_pic_versions", versions)
            val count = sequenceOf("media_count", "all_media_count").mapNotNull {
                user.opt(it)?.toString()?.toLongOrNull()?.takeIf { n -> n >= 0 }
            }.firstOrNull() ?: user.optJSONObject("edge_owner_to_timeline_media")?.opt("count")
                ?.toString()?.toLongOrNull()?.takeIf { it >= 0 }
            val chosen = ProfileParser.avatarUrl(candidates) ?: result.avatarUrl
            val served = buildList {
                user.optJSONObject("hd_profile_pic_url_info")?.let { add(it) }
                for (i in 0 until versions.length()) versions.optJSONObject(i)?.let { add(it) }
            }
            hasLargeAvatar = hasLargeAvatar && chosen == result.avatarUrl ||
                ProfileParser.avatarResolutionHint(chosen.orEmpty()) >= 640L * 640 ||
                served.any { it.optString("url") == chosen && it.optLong("width") >= 640 && it.optLong("height") >= 640 }
            result = result.copy(avatarUrl = chosen, avatarPixels = ProfileParser.avatarArea(candidates, chosen),
                mediaCount = count ?: result.mediaCount)
        }
        // A richer web response may exist even though the initial HTML was sufficient for identity.
        try {
            val variables = JSONObject().put("id", profile.id).put("render_surface", "PROFILE")
                .put("__relay_internal__pv__PolarisCannesGuardianExperienceEnabledrelayprovider", true)
                .put("__relay_internal__pv__PolarisCASB976ProfileEnabledrelayprovider", false)
                .put("__relay_internal__pv__PolarisRepostsConsumptionEnabledrelayprovider", true)
                .put("__relay_internal__pv__PolarisProfileInformTreatmentBannerEnabledrelayprovider", false)
                .put("__relay_internal__pv__PolarisProfileRingsGradientEnabledrelayprovider", true)
                .put("__relay_internal__pv__PolarisShortDramaEnabledrelayprovider", true)
                .put("__relay_internal__pv__PolarisWebSchoolsEnabledrelayprovider", false)
                .put("enable_integrity_filters", true)
            val root = graph("28036671149327607", "PolarisProfilePageContentQuery", variables, webApi = true)
            merge(root.optJSONObject("data")?.optJSONObject("user")
                ?: throw AppError.PublicAccessBlocked("profile-graph-user-missing"))
        }
        catch (e: AppError) { if (e is AppError.RateLimited || e is AppError.PublicAccessBlocked &&
            e.stage == "profile-enrichment-identity") throw e else refusal = e }
        // A cosmetic header enrichment must never replay this browser session
        // through the native mobile info endpoint and pause all subsequent media.
        if ((!hasLargeAvatar || result.mediaCount == null) && !(account != null && accountGraph != null)) {
            try { avatarInfo(profile.id).optJSONObject("user")?.let(::merge) }
            catch (e: AppError) { if (e is AppError.RateLimited || e is AppError.PublicAccessBlocked &&
                e.stage == "profile-enrichment-identity") throw e else refusal = e }
        }
        if (result == profile && refusal != null) throw refusal!!
        profileCache[profile.username] = System.currentTimeMillis() to result
        return result
    }

    @Synchronized fun highlightTray(id: String): JSONObject {
        require(id.matches(Regex("[0-9]+")))
        val tray = JSONArray()
        val seen = mutableSetOf<String>()
        val cursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val variables = JSONObject().put("user_id", id).put("first", 100)
                .put("after", cursor ?: JSONObject.NULL).put("before", JSONObject.NULL).put("last", JSONObject.NULL)
            val root = graph("26970053832668570", "PolarisProfileStoryHighlightsTrayContentQuery", variables, webApi = true)
            val page = InstagramWebMedia.highlights(root, id)
            var added = 0
            for (node in page.nodes) if (seen.add(node.getString("id"))) { tray.put(node); added++ }
            cursor = page.next
            if (cursor != null && (!cursors.add(cursor) || added == 0))
                throw AppError.PublicAccessBlocked("highlight-pagination-stalled")
        } while (cursor != null)
        return JSONObject().put("tray", tray)
    }

    @Synchronized fun reelMedia(id: String): JSONObject? {
        require(id.matches(Regex("(?:highlight:)?[0-9]+")))
        val root = graph("29184890191114309", "PolarisStoriesV3ReelPageStandaloneQuery",
            JSONObject().put("media_id", JSONObject.NULL).put("reel_ids_arr", JSONArray(listOf(id)))
                .put("is_highlight", id.startsWith("highlight:"))
                .put("__relay_internal__pv__PolarisCommunityNoteStoriesLabelEnabledrelayprovider", true), webApi = true)
        return InstagramWebMedia.reel(root, id)
    }

    @Synchronized fun storyReels(id: String): JSONObject =
        JSONObject().put("reel", reelMedia(id) ?: JSONObject.NULL)

    @Synchronized fun profileIdentity(id: String): SessionApi.Profile {
        require(id.matches(Regex("[0-9]{1,24}")))
        if (context.isBlank() && accountGraph == null) prepare("/")
        val variables = JSONObject().put("id", id).put("render_surface", "PROFILE")
            .put("enable_integrity_filters", true)
            .put("__relay_internal__pv__PolarisCannesGuardianExperienceEnabledrelayprovider", true)
            .put("__relay_internal__pv__PolarisCASB976ProfileEnabledrelayprovider", false)
            .put("__relay_internal__pv__PolarisRepostsConsumptionEnabledrelayprovider", true)
                .put("__relay_internal__pv__PolarisProfileInformTreatmentBannerEnabledrelayprovider", false)
                .put("__relay_internal__pv__PolarisProfileRingsGradientEnabledrelayprovider", true)
                .put("__relay_internal__pv__PolarisShortDramaEnabledrelayprovider", true)
            .put("__relay_internal__pv__PolarisWebSchoolsEnabledrelayprovider", false)
        val root = graph("28036671149327607", "PolarisProfilePageContentQuery", variables, webApi = true)
        val user = root.optJSONObject("data")?.optJSONObject("user") ?: throw AppError.NotFound
        if (ProfileParser.identity(user) != id) throw AppError.PublicAccessBlocked("profile-id-mismatch")
        return ProfileParser.parse(user, "").also {
            if (LinkParser.looksLikeUsername(it.username) != it.username) throw AppError.PublicAccessBlocked("profile-username-missing")
            referer = "$web/${it.username}/"
        }
    }

    /** Follow permissions use the same verified browser as media, not a native-app
     * friendship endpoint with a different UA/TLS identity. Missing data denies access. */
    @Synchronized fun follows(profile: SessionApi.Profile): Boolean {
        require(profile.id.matches(Regex("[0-9]{1,24}")))
        referer = "$web/${profile.username}/"
        val variables = JSONObject().put("id", profile.id).put("enable_integrity_filters", true)
            .put("__relay_internal__pv__PolarisCannesGuardianExperienceEnabledrelayprovider", true)
            .put("__relay_internal__pv__PolarisCASB976ProfileEnabledrelayprovider", false)
            .put("__relay_internal__pv__PolarisProfileInformTreatmentBannerEnabledrelayprovider", false)
            .put("__relay_internal__pv__PolarisWebSchoolsEnabledrelayprovider", false)
            .put("__relay_internal__pv__PolarisProfileRingsGradientEnabledrelayprovider", true)
            .put("__relay_internal__pv__PolarisRepostsConsumptionEnabledrelayprovider", true)
            .put("__relay_internal__pv__PolarisShortDramaEnabledrelayprovider", true)
        val user = graph("28036671149327607", "PolarisProfilePageContentQuery", variables, webApi = true)
            .optJSONObject("data")?.optJSONObject("user") ?: throw AppError.PublicAccessBlocked("profile-permission-missing")
        if (ProfileParser.identity(user) != profile.id || !user.optString("username").equals(profile.username, true))
            throw AppError.PublicAccessBlocked("profile-permission-identity")
        return user.optJSONObject("friendship_status")?.optBoolean("following", false) == true
    }

    @Synchronized fun avatarInfo(id: String): JSONObject {
        require(id.isNotBlank() && id.all(Char::isDigit))
        return json("/api/v1/users/$id/info/", "public-avatar-info", isMobile = true)
    }

    @Synchronized fun publicJson(path: String): JSONObject = json(path, "public-profile-media")
}
