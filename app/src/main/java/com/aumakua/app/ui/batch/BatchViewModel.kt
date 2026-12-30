package com.aumakua.app.ui.batch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aumakua.app.core.AppError
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.*
import com.aumakua.app.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Resolve once into an ordered preview; no downloads are enqueued by the scan. */
class BatchViewModel(private val container: AppContainer) : ViewModel() {
    data class Entry(val url: String, val posts: List<PostInfo> = emptyList(),
                     val external: List<ExternalMedia> = emptyList(), val error: AppError? = null)
    data class State(val entries: List<Entry> = emptyList(), val busy: Boolean = false,
                     val scanned: Int = 0, val total: Int = 0, val rejectedInputs: Int = 0)
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    private var scan: Job? = null

    fun scan(urls: List<String>, rejectedInputs: Int = 0) {
        if (mutable.value.busy) return
        scan = viewModelScope.launch {
            mutable.value = State(busy = true, total = urls.size, rejectedInputs = rejectedInputs)
            try {
                for ((index, url) in urls.withIndex()) {
                    ensureActive()
                    val entry = try {
                        val link = ServiceLinks.parse(url)
                        if (link != null) Entry(url, external = ExternalEngine.metadata(container.appContext, link))
                        else Entry(url, posts = withContext(Dispatchers.IO) { BatchResolver.resolve(container, url) })
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Entry(url, error = AppError.fromThrowable(e)) }
                    mutable.value = mutable.value.copy(entries = mutable.value.entries + entry, scanned = index + 1)
                    // Respect a rate-limit refusal rather than hammering the remaining Instagram URLs.
                    if (entry.error is AppError.RateLimited) break
                }
            } finally { mutable.value = mutable.value.copy(busy = false) }
        }
    }
    fun stop() { scan?.cancel() }

    suspend fun download(selected: Set<String>, zip: Boolean, choices: Map<String, Int>) {
        val entries = mutable.value.entries
        val posts = selectedPosts(entries, selected, choices)
        if (zip) {
            val seenExternal = mutableSetOf<String>()
            val sources = entries.mapIndexedNotNull { ei, entry ->
                val link = ServiceLinks.parse(entry.url) ?: return@mapIndexedNotNull null
                val service = link.service
                val media = entry.external.filterIndexed { index, _ -> selected.isEmpty() || key(ei, -1, index) in selected }
                    .filter { item -> seenExternal.add("$service:${item.id}") }
                if (media.isEmpty()) null else org.json.JSONObject().put("external_url", entry.url)
                    .put("selected_ids", org.json.JSONArray(media.map { it.id }))
                    .put("choices", org.json.JSONObject(entry.external.mapIndexedNotNull { index, item ->
                        choices[key(ei, -1, index)]?.let { item.id to it }
                    }.toMap()))
            }
            DownloadLauncher.launchBundle(container, posts, sources, "Batch · ${entries.size}")
            return
        }
        if (posts.isNotEmpty()) DownloadLauncher.launch(container, DownloadLauncher.Request(posts,
            "Batch · ${posts.size}", "batch-preview", if (zip) "ZIP" else "GROUP",
            if (zip) DownloadWorker.MODE_ZIP else DownloadWorker.MODE_FILES,
            SettingsRepository.Quality.HIGHEST, true))
        val seenExternal = mutableSetOf<String>()
        entries.forEachIndexed { ei, entry ->
            val link = ServiceLinks.parse(entry.url) ?: return@forEachIndexed
            val media = entry.external.filterIndexed { index, _ -> selected.isEmpty() || key(ei, -1, index) in selected }
                .filter { item -> seenExternal.add("${link.service}:${item.id}") }
            if (media.isNotEmpty()) DownloadLauncher.launchExternal(container, entry.url,
                media.first().collectionName ?: media.first().title, media.map { it.id }.toSet(),
                entry.external.mapIndexedNotNull { index, item ->
                    choices[key(ei, -1, index)]?.let { item.id to it }
                }.toMap(), zip)
        }
    }
    companion object {
        fun key(entry: Int, post: Int, item: Int) = "$entry:$post:$item"

        /** Count the canonical media units that the same selection will actually queue. */
        internal fun selectedItemCount(entries: List<Entry>, selected: Set<String>): Int {
            val posts = selectedPosts(entries, selected, emptyMap())
            val instagram = posts.sumOf { maxOf(1, it.items.size, it.sourceItemCount) }
            val external = linkedSetOf<String>()
            entries.forEachIndexed { ei, entry ->
                val link = ServiceLinks.parse(entry.url) ?: return@forEachIndexed
                entry.external.forEachIndexed { index, item ->
                    if (selected.isEmpty() || key(ei, -1, index) in selected)
                        external += "${link.service}:${item.id}"
                }
            }
            return instagram + external.size
        }

        /** Apply UI selections before queuing and collapse shared-post aliases by canonical ID. */
        internal fun selectedPosts(entries: List<Entry>, selected: Set<String>, choices: Map<String, Int>): List<PostInfo> {
            val resolved = entries.flatMapIndexed { ei, entry -> entry.posts.mapIndexedNotNull { pi, post ->
                val items = post.items.filter { selected.isEmpty() || key(ei, pi, it.index) in selected }.map { item ->
                    val edge = choices[key(ei, pi, item.index)] ?: 0
                    if (!item.isVideo || edge == 0) item else item.copy(videoVariants = item.videoVariants.filter { variant ->
                        (if (variant.width > 0 && variant.height > 0) minOf(variant.width, variant.height)
                            else maxOf(variant.width, variant.height)) == edge
                    })
                }
                if (items.isEmpty()) null else {
                    val identity = post.mediaId?.let { "id:$it" } ?: post.shortcode?.let { "code:$it" } ?: "source:$ei:$pi"
                    val expected = if (selected.isEmpty()) maxOf(post.sourceItemCount, items.size) else items.size
                    identity to post.copy(items = items, sourceItemCount = expected)
                }
            } }
            return resolved.groupBy({ it.first }, { it.second }).values.map { aliases ->
                    if (aliases.size == 1) aliases.single()
                    else {
                        val first = aliases.first()
                        val items = aliases.flatMap { it.items }.distinctBy { it.mediaId ?: "index:${it.index}" }
                        val expected = if (selected.isEmpty()) maxOf(items.size, aliases.maxOf { it.sourceItemCount }) else items.size
                        first.copy(items = items, sourceItemCount = expected)
                    }
                }
        }
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = BatchViewModel(container) as T
        }
    }
}
