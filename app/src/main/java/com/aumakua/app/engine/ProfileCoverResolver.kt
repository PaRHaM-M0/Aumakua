package com.aumakua.app.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Known public posts only. Reuse the exact single-post resolver used by Batch.
 * Bound concurrent work and cache only validated successes, never failed access.
 */
class ProfileCoverResolver(private val load: (String, LinkParser.Parsed.Post.Kind) -> PostInfo,
    private val clock: () -> Long = System::currentTimeMillis) {
    private val permits = Semaphore(2)
    private val lock = Mutex()
    private val keyLocks = List(16) { Mutex() }
    private val cache = linkedMapOf<String, Pair<Long, PostInfo>>()

    suspend fun resolve(post: PostInfo): PostInfo? {
        val code = post.shortcode?.takeIf { it.isNotBlank() } ?: return null
        val parsed = LinkParser.parse(post.permalink) as? LinkParser.Parsed.Post ?: return null
        if (parsed.code != code) return null
        val key = "${post.ownerUsername.lowercase(java.util.Locale.ROOT)}:$code"
        return keyLocks[(key.hashCode() and Int.MAX_VALUE) % keyLocks.size].withLock {
            val cached = lock.withLock { cache[key]?.takeIf { clock() - it.first in 0 until 120_000L }?.second }
            if (cached != null) return@withLock cached
            permits.withPermit {
                val result = withContext(Dispatchers.IO) { load(code, parsed.kind) }
                if (result.shortcode != code || result.ownerUsername.isBlank() ||
                    !result.ownerUsername.equals(post.ownerUsername, true)) return@withPermit null
                if (result.thumbUrl.isNullOrBlank() && result.items.none { !it.imageUrl.isNullOrBlank() }) return@withPermit null
                lock.withLock {
                    if (cache.size >= 100) cache.remove(cache.keys.first())
                    cache[key] = clock() to result
                }
                result
            }
        }
    }
}
