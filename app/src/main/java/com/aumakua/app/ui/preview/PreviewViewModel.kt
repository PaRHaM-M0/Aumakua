package com.aumakua.app.ui.preview

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aumakua.app.core.AppError
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.LinkParser
import com.aumakua.app.engine.MediaItem
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.PostType
import com.aumakua.app.work.DownloadLauncher
import com.aumakua.app.work.DownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PreviewViewModel(
    private val container: AppContainer,
    private val url: String,
) : ViewModel() {

    sealed class State {
        data object Loading : State()
        data class Loaded(val post: PostInfo, val requestedItemUnavailable: Boolean = false) : State()
        data class Failed(val error: AppError) : State()
        data class ProfileRedirect(val username: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state

    private val _started = MutableStateFlow(false)
    val started: StateFlow<Boolean> = _started

    var selectionMode by androidx.compose.runtime.mutableStateOf(false)
    var selected by androidx.compose.runtime.mutableStateOf(setOf<Int>())
    var zipMode by androidx.compose.runtime.mutableStateOf(false)
    var qualityChoices by androidx.compose.runtime.mutableStateOf(emptyMap<String, Int>())

    val quality: SettingsRepository.Quality get() = container.settings.defaultQuality

    private var loadJob: kotlinx.coroutines.Job? = null

    fun acknowledgeStarted() { _started.value = false }

    fun load(force: Boolean = false) {
        if (loadJob?.isActive == true || !force && _state.value is State.Loaded) return
        _state.value = State.Loading
        loadJob = viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) { resolve() }
        }
    }

    fun loadPrivate(username: String) {
        val parsed = LinkParser.parse(url) as? LinkParser.Parsed.Post ?: return
        if (loadJob?.isActive == true) return
        _state.value = State.Loading
        loadJob = viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                try { State.Loaded(container.sessionApi.privatePostByCode(username, parsed.code, parsed.kind)) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { State.Failed(AppError.fromThrowable(e)) }
            }
        }
    }

    private fun resolve(): State {
        return try {
            val parsed = LinkParser.parse(url)
            if ((parsed is LinkParser.Parsed.Highlight || parsed is LinkParser.Parsed.Story) &&
                com.aumakua.app.engine.InstagramAccessPolicy.collectionNeedsAccount("story", container.session.isLoggedIn())) {
                if (!container.session.isLoggedIn()) return State.Failed(AppError.LoginRequired)
                if (!container.publicAccountMode()) return State.Failed(AppError.PublicAccessBlocked("account-consent-required"))
            }
            when (parsed) {
                is LinkParser.Parsed.Invalid ->
                    State.Failed(AppError.InvalidLink(url))

                is LinkParser.Parsed.Profile ->
                    State.ProfileRedirect(parsed.username)

                is LinkParser.Parsed.Post -> resolvePost(parsed)

                is LinkParser.Parsed.Story -> resolveStory(parsed)

                is LinkParser.Parsed.Highlight -> resolveHighlight(parsed)

                is LinkParser.Parsed.Share -> resolveShare(parsed)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: AppError) {
            State.Failed(e)
        } catch (t: Throwable) {
            State.Failed(AppError.fromThrowable(t))
        }
    }

    private fun resolvePost(parsed: LinkParser.Parsed.Post): State {
        if (container.publicAccountMode()) return State.Loaded(container.sessionApi.postByCode(parsed.code, parsed.kind))
        // Public embed first (no login, no account risk).
        val embedResult = try {
            container.embed.resolve(parsed.code, parsed.kind)
        } catch (e: AppError) {
            if (e is AppError.LoginRequired || e is AppError.PrivateContent ||
                e is AppError.Deleted || e is AppError.NotFound ||
                e is AppError.Unknown || e is AppError.PublicAccessBlocked
            ) {
                // Fall back to the authenticated path when a session exists.
                if (container.session.isLoggedIn()) {
                    val post = container.sessionApi.postByCode(parsed.code, parsed.kind)
                    return State.Loaded(post)
                }
            }
            throw e
        }
        return State.Loaded(embedResult.post)
    }

    private fun resolveStory(parsed: LinkParser.Parsed.Story): State {
        if (parsed.mediaId != null) return State.Loaded(container.sessionApi.storyAsPost(parsed.username,
            container.sessionApi.exactStory(parsed.username, parsed.mediaId)))
        val stories = container.sessionApi.activeStories(parsed.username)
        if (stories.isEmpty()) return State.Failed(AppError.ExpiredStory)
        if (parsed.mediaId == null && parsed.providerKey == null) {
            val posts = stories.map { container.sessionApi.storyAsPost(parsed.username, it) }
            return State.Loaded(posts.first().copy(mediaId = null,
                permalink = "https://www.instagram.com/stories/${parsed.username}/",
                items = posts.flatMap { it.items }.mapIndexed { i, item -> item.copy(index = i + 1) }))
        }
        val story = stories.find { if (parsed.providerKey != null) it.providerKey == parsed.providerKey
            else LinkParser.sameMediaId(it.mediaId, parsed.mediaId) }
            ?: return State.Failed(if (stories.any { it.providerKey != null })
                AppError.PublicAccessBlocked("anonymous-original-story-id-unavailable") else AppError.ExpiredStory)
        return State.Loaded(container.sessionApi.storyAsPost(parsed.username, story))
    }

    private fun resolveHighlight(parsed: LinkParser.Parsed.Highlight): State {
        val media = container.sessionApi.highlightMedia(parsed.highlightId, parsed.ownerId)
        if (media.isEmpty()) return State.Failed(AppError.NotFound)
        // Show the whole highlight as one collection so the user can pick items.
        val items = media.flatMap { p -> p.items.map { it.copy(mediaId = it.mediaId ?: p.mediaId) } }
            .mapIndexed { i, item -> item.copy(index = i + 1) }
        val missingRequestedItem = parsed.mediaId != null && items.none { LinkParser.sameMediaId(it.mediaId, parsed.mediaId) }
        val first = media.first()
        return State.Loaded(
            first.copy(
                type = PostType.HIGHLIGHT,
                mediaId = "highlight:" + parsed.highlightId,
                items = items,
                caption = media.mapNotNull { it.caption }.joinToString("\n\n")
                    .takeIf { it.isNotBlank() },
                takenAt = media.maxOfOrNull { it.takenAt ?: 0L }?.takeIf { it > 0 },
            ),
            requestedItemUnavailable = missingRequestedItem,
        )
    }

    private fun resolveShare(parsed: LinkParser.Parsed.Share): State {
        // Follow the share redirect to the final post URL.
        val finalUrl = try {
            val resp = com.aumakua.app.engine.Http.get(
                "https://www.instagram.com/share/${parsed.token}/",
                mapOf("User-Agent" to com.aumakua.app.engine.Http.WEB_USER_AGENT),
            )
            resp.use { it.request.url.toString() }
        } catch (t: Throwable) {
            return State.Failed(AppError.InvalidLink(url))
        }
        val newParsed = LinkParser.parse(finalUrl)
        return if (newParsed is LinkParser.Parsed.Post) {
            resolvePost(newParsed)
        } else {
            State.Failed(AppError.InvalidLink(finalUrl))
        }
    }

    /**
     * Starts the download for the selected item indexes.
     * @param zip true = one ZIP with manifests, false = separate files.
     */
    fun download(post: PostInfo, selectedIndexes: Set<Int>, zip: Boolean, choices: Map<String, Int> = emptyMap()) {
        val items = com.aumakua.app.engine.MediaSelection.items(post.items, selectedIndexes)
        if (items.isEmpty()) return
        val configured = items.map { item ->
            val edge = choices[item.index.toString()] ?: 0
            if (!item.isVideo || edge == 0) item else item.copy(videoVariants = item.videoVariants.filter { variant ->
                val actual = if (variant.width > 0 && variant.height > 0) minOf(variant.width, variant.height)
                    else maxOf(variant.width, variant.height)
                actual == edge
            })
        }
        val trimmed = post.copy(items = configured, receivedAt = System.currentTimeMillis())
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                DownloadLauncher.launch(
                    container,
                    DownloadLauncher.Request(
                        posts = listOf(trimmed),
                        title = "${trimmed.ownerUsername.ifBlank { "post" }}" +
                            (trimmed.shortcode?.let { " · $it" } ?: ""),
                        source = trimmed.permalink.ifBlank { url },
                        kind = if (zip) "ZIP" else if (items.size > 1) "GROUP" else "SINGLE",
                        mode = if (zip) DownloadWorker.MODE_ZIP else DownloadWorker.MODE_FILES,
                        quality = if (choices.isNotEmpty()) SettingsRepository.Quality.HIGHEST else container.settings.defaultQuality,
                        notify = false,
                    ),
                )
            }
            _started.value = true
        }
    }

    companion object {
        fun factory(container: AppContainer, url: String) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                PreviewViewModel(container, url) as T
        }
    }
}
