package com.aumakua.app.ui.monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.data.db.MonitoredPageEntity
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.SessionApi
import com.aumakua.app.ui.components.EmptyState
import com.aumakua.app.work.DownloadLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MonitorDetailViewModel(
    private val container: AppContainer,
    private val pageId: Long,
) : androidx.lifecycle.ViewModel() {

    sealed class State {
        data object Loading : State()
        data class Loaded(
            val page: MonitoredPageEntity,
            val posts: List<PostInfo>,
            val stories: List<SessionApi.StoryItem>,
            val highlights: List<SessionApi.Highlight>,
        ) : State()

        data class Failed(val error: AppError) : State()
        data object NeedLogin : State()
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state

    private val _started = MutableStateFlow(false)
    val started: StateFlow<Boolean> = _started

    fun load() {
        _state.value = State.Loading
        viewModelScope.launch {
            val page = container.monitorRepo.getById(pageId)
                ?: run { _state.value = State.Failed(AppError.NotFound); return@launch }
            if (!container.session.isLoggedIn()) {
                _state.value = State.NeedLogin
                return@launch
            }
            try {
                val posts = withContext(Dispatchers.IO) { container.sessionApi.allPosts(page.username) }
                val stories = runCatching { container.sessionApi.activeStories(page.username) }
                    .getOrDefault(emptyList())
                val highlights = runCatching { container.sessionApi.highlights(page.username) }
                    .getOrDefault(emptyList())
                _state.value = State.Loaded(page, posts, stories, highlights)
            } catch (e: AppError) {
                _state.value = State.Failed(e)
            } catch (t: Throwable) {
                _state.value = State.Failed(AppError.fromThrowable(t))
            }
        }
    }

    fun downloadPosts(posts: List<PostInfo>) {
        if (posts.isEmpty()) return
        viewModelScope.launch {
            DownloadLauncher.launch(
                container,
                DownloadLauncher.Request(
                    posts = posts,
                    title = "${posts.first().ownerUsername} · ${posts.size}",
                    source = "https://www.instagram.com/${posts.first().ownerUsername}/",
                    kind = if (posts.size > 1) "ZIP" else "SINGLE",
                    mode = if (posts.size > 1) {
                        DownloadWorkerModes.ZIP
                    } else {
                        DownloadWorkerModes.FILES
                    },
                    quality = container.settings.defaultQuality,
                    notify = false,
                ),
            )
            _started.value = true
        }
    }

    fun downloadStories(
        username: String,
        stories: List<SessionApi.StoryItem>,
    ) {
        if (stories.isEmpty()) return
        viewModelScope.launch {
            val posts = stories.map { container.sessionApi.storyAsPost(username, it) }
            DownloadLauncher.launch(
                container,
                DownloadLauncher.Request(
                    posts = posts,
                    title = "$username · stories",
                    source = "https://www.instagram.com/$username/",
                    kind = if (posts.size > 1) "ZIP" else "SINGLE",
                    mode = if (posts.size > 1) {
                        DownloadWorkerModes.ZIP
                    } else {
                        DownloadWorkerModes.FILES
                    },
                    quality = container.settings.defaultQuality,
                    notify = false,
                ),
            )
            _started.value = true
        }
    }

    fun downloadHighlights(username: String, highlightId: String, title: String) {
        viewModelScope.launch {
            val media = container.sessionApi.highlightMedia(highlightId)
            if (media.isEmpty()) return@launch
            DownloadLauncher.launch(
                container,
                DownloadLauncher.Request(
                    posts = media,
                    title = "$username · $title",
                    source = "https://www.instagram.com/$username/",
                    kind = "ZIP",
                    mode = DownloadWorkerModes.ZIP,
                    quality = container.settings.defaultQuality,
                    notify = false,
                ),
            )
            _started.value = true
        }
    }

    fun loadHighlightItems(
        highlightId: String,
        callback: (List<PostInfo>) -> Unit,
    ) {
        viewModelScope.launch {
            val media = runCatching { container.sessionApi.highlightMedia(highlightId) }
                .getOrDefault(emptyList())
            callback(media)
        }
    }

    companion object {
        fun factory(container: AppContainer, pageId: Long) =
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                    MonitorDetailViewModel(container, pageId) as T
            }
    }
}

private object DownloadWorkerModes {
    const val ZIP = com.aumakua.app.work.DownloadWorker.MODE_ZIP
    const val FILES = com.aumakua.app.work.DownloadWorker.MODE_FILES
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorDetailScreen(
    container: AppContainer,
    pageId: Long,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onDownloadStarted: () -> Unit,
) {
    val vm: MonitorDetailViewModel = viewModel(
        factory = MonitorDetailViewModel.factory(container, pageId),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val started by vm.started.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var selectedPosts by remember { mutableStateOf(setOf<Int>()) }
    var selectedStories by remember { mutableStateOf(setOf<String>()) }
    var highlightDialog by remember { mutableStateOf<SessionApi.Highlight?>(null) }

    LaunchedEffect(pageId) { vm.load() }
    com.aumakua.app.ui.components.PageReloadEffect(state is MonitorDetailViewModel.State.Loading) { vm.load() }
    LaunchedEffect(started) {
        if (started) onDownloadStarted()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (val s = state) {
                            is MonitorDetailViewModel.State.Loaded -> "@${s.page.username}"
                            else -> stringResource(R.string.preview_title)
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.close),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { vm.load() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.monitor_check_now),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when (val s = state) {
            is MonitorDetailViewModel.State.Loading -> Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            MonitorDetailViewModel.State.NeedLogin -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    icon = Icons.Default.Visibility,
                    title = stringResource(R.string.err_login_required),
                )
                Button(onClick = onOpenLogin) {
                    Text(stringResource(R.string.login_button))
                }
            }

            is MonitorDetailViewModel.State.Failed -> EmptyState(
                icon = Icons.Default.Refresh,
                title = stringResource(
                    when (s.error.messageKey) {
                        "err_private" -> R.string.err_private
                        "err_login_required" -> R.string.err_login_required
                        "err_rate_limited" -> R.string.err_rate_limited
                        "error_network" -> R.string.error_network
                        else -> R.string.error_generic
                    },
                ),
                modifier = Modifier.padding(top = 64.dp),
            )

            is MonitorDetailViewModel.State.Loaded -> {
                val page = s.page
                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        12.dp, 8.dp, 12.dp, 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // ---- Recent posts ----
                    item {
                        SectionHeader(
                            title = stringResource(R.string.archive_type_post),
                            action = {
                                if (s.posts.isNotEmpty()) {
                                    FilterChip(
                                        selected = selectedPosts.size == s.posts.size,
                                        onClick = {
                                            selectedPosts =
                                                if (selectedPosts.size == s.posts.size) {
                                                    emptySet()
                                                } else {
                                                    s.posts.mapIndexed { i, _ -> i }.toSet()
                                                }
                                        },
                                        label = {
                                            Text(
                                                if (selectedPosts.size == s.posts.size) {
                                                    stringResource(R.string.clear_selection)
                                                } else {
                                                    stringResource(R.string.select_all)
                                                },
                                            )
                                        },
                                    )
                                }
                            },
                        )
                    }
                    if (s.posts.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.archive_empty),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    } else {
                        item {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((((s.posts.size + 2) / 3) * 120).dp),
                                userScrollEnabled = false,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(s.posts, key = { it.permalink + (it.mediaId ?: "") }) { post ->
                                    val idx = s.posts.indexOf(post)
                                    PostThumb(
                                        post = post,
                                        selected = idx in selectedPosts,
                                        onClick = {
                                            selectedPosts =
                                                if (idx in selectedPosts) {
                                                    selectedPosts - idx
                                                } else {
                                                    selectedPosts + idx
                                                }
                                        },
                                    )
                                }
                            }
                        }
                        item {
                            Button(
                                onClick = {
                                    vm.downloadPosts(
                                        selectedPosts.sorted().mapNotNull { s.posts.getOrNull(it) },
                                    )
                                },
                                enabled = selectedPosts.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.preview_download_selected))
                            }
                        }
                    }

                    // ---- Active stories ----
                    item {
                        SectionHeader(title = stringResource(R.string.archive_type_story))
                    }
                    if (s.stories.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.empty_generic),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    } else {
                        items(s.stories, key = { "st${it.mediaId}" }) { story ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedStories =
                                            if (story.mediaId in selectedStories) {
                                                selectedStories - story.mediaId
                                            } else {
                                                selectedStories + story.mediaId
                                            }
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                ) {
                                    story.imageUrl?.let {
                                        AsyncImage(
                                            model = it,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    stringResource(R.string.archive_type_story) +
                                        " · " +
                                        (story.takenAt?.let {
                                            java.text.SimpleDateFormat(
                                                "HH:mm",
                                                java.util.Locale.getDefault(),
                                            ).format(java.util.Date(it * 1000))
                                        } ?: ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                if (story.mediaId in selectedStories) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        item {
                            Button(
                                onClick = {
                                    vm.downloadStories(
                                        page.username,
                                        s.stories.filter { it.mediaId in selectedStories },
                                    )
                                },
                                enabled = selectedStories.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.preview_download_selected))
                            }
                        }
                    }

                    // ---- Highlights ----
                    item {
                        SectionHeader(title = stringResource(R.string.archive_type_highlight))
                    }
                    if (s.highlights.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.empty_generic),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    items(s.highlights, key = { "hl${it.id}" }) { hl ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { highlightDialog = hl }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(50)),
                                ) {
                                    hl.coverUrl?.let {
                                        AsyncImage(
                                            model = it,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        hl.title.ifBlank { "#" + hl.id },
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        "${hl.mediaCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        vm.downloadHighlights(
                                            page.username,
                                            hl.id,
                                            hl.title.ifBlank { "highlight" },
                                        )
                                    },
                                ) {
                                    Text(stringResource(R.string.preview_mode_zip))
                                }
                            }
                        }
                    }
                }

                highlightDialog?.let { hl ->
                    HighlightItemsDialog(
                        container = container,
                        highlight = hl,
                        vm = vm,
                        onDismiss = { highlightDialog = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        action()
    }
}

@Composable
private fun PostThumb(post: PostInfo, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        val thumb = post.thumbUrl
        if (thumb != null) {
            AsyncImage(
                model = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
        if (post.items.firstOrNull()?.isVideo == true) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp),
            )
        }
        if (selected) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
            )
        }
    }
}

@Composable
private fun HighlightItemsDialog(
    container: AppContainer,
    highlight: SessionApi.Highlight,
    vm: MonitorDetailViewModel,
    onDismiss: () -> Unit,
) {
    var items by remember { mutableStateOf<List<PostInfo>?>(null) }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    LaunchedEffect(highlight.id) {
        vm.loadHighlightItems(highlight.id) { items = it }
    }
    Dialog(onDismissRequest = onDismiss) {
        Card(Modifier.fillMaxWidth().padding(8.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    highlight.title.ifBlank { "#" + highlight.id },
                    style = MaterialTheme.typography.titleMedium,
                )
                val list = items
                if (list == null) {
                    Box(
                        Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                } else if (list.isEmpty()) {
                    Text(stringResource(R.string.empty_generic))
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((((list.size + 2) / 3) * 100).dp),
                        userScrollEnabled = false,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(list, key = { it.mediaId ?: it.permalink }) { post ->
                            val idx = list.indexOf(post)
                            PostThumb(
                                post = post,
                                selected = idx in selected,
                                onClick = {
                                    selected =
                                        if (idx in selected) selected - idx else selected + idx
                                },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                selected =
                                    if (selected.size == list.size) emptySet()
                                    else list.mapIndexed { i, _ -> i }.toSet()
                            },
                        ) {
                            Text(
                                if (selected.size == list.size) {
                                    stringResource(R.string.clear_selection)
                                } else {
                                    stringResource(R.string.select_all)
                                },
                            )
                        }
                        Button(
                            onClick = {
                                val chosen = selected.sorted().mapNotNull { list.getOrNull(it) }
                                if (chosen.isNotEmpty()) {
                                    vm.downloadPosts(chosen)
                                    onDismiss()
                                }
                            },
                            enabled = selected.isNotEmpty(),
                        ) {
                            Text(stringResource(R.string.preview_download_selected))
                        }
                    }
                }
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.close))
                }
            }
        }
    }
}
