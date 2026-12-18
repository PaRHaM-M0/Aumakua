package com.aumakua.app.ui.monitor

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.engine.*
import com.aumakua.app.ui.components.errorMessage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Separate guest client: this task can neither read nor receive an account cookie. */
class AnalyticsViewModel : ViewModel() {
    data class State(val username: String = "", val pages: Int = 0, val scanned: Int = 0,
        val busy: Boolean = false, val complete: Boolean = false, val error: AppError? = null,
        val likes: PostInfo? = null, val views: PostInfo? = null, val comments: PostInfo? = null,
        val results: List<PostInfo> = emptyList())
    val state = MutableStateFlow(State())
    private val client = PublicInstagramClient()
    private var profile: SessionApi.Profile? = null
    private var cursor: String? = null
    private val cursors = mutableSetOf<String>()
    private val seen = mutableSetOf<String>()
    private var job: Job? = null
    private var notBefore = 0L
    fun stop() { job?.cancel(); state.value = state.value.copy(busy = false) }
    fun start(input: String, more: Boolean = false) {
        if (state.value.busy) return
        val name = LinkParser.profileUsername(input) ?: return
        if (!more || profile?.username != name) {
            state.value = State(username = name); profile = null; cursor = null; seen.clear(); cursors.clear()
        }
        job = viewModelScope.launch {
            state.value = state.value.copy(busy = true, error = null)
            try {
                delay((notBefore - System.currentTimeMillis()).coerceAtLeast(0))
                val owner = profile ?: withContext(Dispatchers.IO) { client.profileMetadata(name) }.also { profile = it }
                if (owner.isPrivate || !owner.privacyKnown) throw AppError.PublicAccessBlocked("analytics-public-only")
                repeat(20) {
                    ensureActive()
                    // One page every three seconds, at most twenty pages per explicit action.
                    delay((notBefore - System.currentTimeMillis()).coerceAtLeast(0))
                    notBefore = System.currentTimeMillis() + 3000
                    val root = withContext(Dispatchers.IO) { client.feed(owner.id, cursor) }
                    val nodes = root.optJSONArray("items") ?: throw AppError.PublicAccessBlocked("analytics-items")
                    var nextState = state.value
                    for (i in 0 until nodes.length()) {
                        val node = nodes.getJSONObject(i)
                        val code = node.optString("code").ifBlank { node.optString("shortcode") }.ifBlank {
                            runCatching { LinkParser.shortcodeFromMediaId(node.optString("pk").ifBlank { node.optString("id") }.substringBefore('_')) }.getOrDefault("")
                        }
                        if (code.isBlank() || !seen.add(code)) continue
                        val post = EmbedResolver.nodeToPost(node, LinkParser.permalink(code, LinkParser.Parsed.Post.Kind.P), code, LinkParser.Parsed.Post.Kind.P)
                        nextState = nextState.copy(scanned = nextState.scanned + 1, results = nextState.results + post,
                            likes = if (post.likeCount != null && post.likeCount >= 0 && post.likeCount > (nextState.likes?.likeCount ?: -1)) post else nextState.likes,
                            views = if (post.items.any { it.isVideo } && post.viewCount != null && post.viewCount >= 0 && post.viewCount > (nextState.views?.viewCount ?: -1)) post else nextState.views,
                            comments = if (post.commentCount != null && post.commentCount >= 0 && post.commentCount > (nextState.comments?.commentCount ?: -1)) post else nextState.comments)
                    }
                    val moreAvailable = root.optBoolean("more_available")
                    val next = root.optString("next_max_id").takeIf { it.isNotBlank() && it != "null" }
                    if (moreAvailable && (next == null || !cursors.add(next))) throw AppError.PublicAccessBlocked("analytics-cursor")
                    cursor = next
                    state.value = nextState.copy(pages = nextState.pages + 1, complete = !moreAvailable)
                    if (!moreAvailable) return@launch
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val error = AppError.fromThrowable(e)
                if (error is AppError.RateLimited) notBefore = System.currentTimeMillis() + 900_000L
                state.value = state.value.copy(error = error)
            } finally { state.value = state.value.copy(busy = false) }
        }
    }
}

@Composable
internal fun AnalyticsCard(container: com.aumakua.app.di.AppContainer, onPreview: (String) -> Unit = {}) {
    val vm: AnalyticsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf(state.username) }
    var chooseFavorite by remember { mutableStateOf(false) }
    if (chooseFavorite) com.aumakua.app.ui.components.FavoriteProfilePicker(container.favorites,
        { chooseFavorite = false }, { input = it.username; chooseFavorite = false })
    val ranked = remember(state.results) { state.results.sortedByDescending { it.likeCount ?: -1L } }
    var showResults by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (showResults) AlertDialog(onDismissRequest = { showResults = false },
        title = { Text(stringResource(R.string.analytics_results, state.results.size)) },
        text = {
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ranked.size, key = { ranked[it].permalink }) { index ->
                    val post = ranked[index]
                    Card(onClick = { showResults = false; onPreview(post.permalink) }) {
                        Column {
                            Box {
                                AsyncImage(post.thumbUrl, null, Modifier.fillMaxWidth().aspectRatio(1f),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                Surface(Modifier.padding(4.dp), shape = androidx.compose.foundation.shape.CircleShape) {
                                    Text("#${index + 1}", Modifier.padding(horizontal = 5.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Text("♥ " + (post.likeCount?.let { java.text.NumberFormat.getIntegerInstance().format(it) } ?: "—"),
                                Modifier.padding(6.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({ showResults = false }) { Text(stringResource(R.string.close)) } })
    val context = androidx.compose.ui.platform.LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.analytics_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.analytics_note), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(input, { input = it }, enabled = !state.busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = { IconButton({ chooseFavorite = true }, enabled = !state.busy) {
                    Icon(androidx.compose.material.icons.Icons.Default.Star, stringResource(R.string.favorites_title))
                } })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vm.start(input) }, enabled = !state.busy && LinkParser.profileUsername(input) != null) { Text(stringResource(R.string.analytics_start)) }
                if (state.busy) TextButton({ vm.stop() }) { Text(stringResource(R.string.analytics_stop)) }
                else if (state.pages > 0 && !state.complete && state.username == input) TextButton({ vm.start(input, true) }) { Text(stringResource(R.string.analytics_more)) }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.pages > 0) Text(stringResource(if (state.complete) R.string.analytics_complete else R.string.analytics_partial, state.scanned, state.pages), style = MaterialTheme.typography.bodySmall)
            if (state.scanned > 0) OutlinedButton({ showResults = true }) {
                Text(stringResource(R.string.analytics_results, state.results.size))
            }
            if (state.complete && state.scanned == 0) Text(stringResource(R.string.analytics_no_results))
            state.error?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
            listOf(Triple(R.string.analytics_likes, state.likes, state.likes?.likeCount),
                Triple(R.string.analytics_views, state.views, state.views?.viewCount),
                Triple(R.string.analytics_comments, state.comments, state.comments?.commentCount)).forEach { (label, post, count) ->
                if (post != null) {
                    Row {
                        AsyncImage(post.thumbUrl, null, Modifier.size(56.dp))
                        TextButton({ onPreview(post.permalink) }) {
                            Text("${stringResource(label)}: $count")
                        }
                    }
                }
            }
        }
    }
}
