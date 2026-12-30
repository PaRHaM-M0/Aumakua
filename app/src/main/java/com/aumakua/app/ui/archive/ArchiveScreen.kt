@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.aumakua.app.ui.archive

import android.content.ContentValues
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.DateTimeFormat
import com.aumakua.app.data.db.ArchiveEntity
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.components.EmptyState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray

class ArchiveViewModel(private val container: AppContainer) : ViewModel() {

    val query = MutableStateFlow("")
    val sortBy = MutableStateFlow("received") // received | published | page | type
    val desc = MutableStateFlow(true)

    val items: StateFlow<List<ArchiveEntity>> =
        combine(query, sortBy, desc) { q, s, d -> Triple(q, s, d) }
            .let { trio ->
                // Re-query against Room whenever inputs change.
                trio.flatMapLatestCompat { (q, s, d) ->
                    container.archiveRepo.search(q, s, d)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setQuery(q: String) {
        query.value = q
    }

    fun setSort(field: String) {
        sortBy.value = field
    }

    fun toggleDesc() {
        desc.value = !desc.value
    }

    fun delete(ids: List<String>) {
        viewModelScope.launch(Dispatchers.IO) { container.archiveRepo.delete(ids) }
    }

    /** Writes a JSON export into Download/Aumakua via MediaStore. */
    fun export(onDone: (String?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val json = container.archiveRepo.exportJson()
                val name = "Aumakua_archive_" +
                    java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.ROOT)
                        .format(java.util.Date()) + ".json"
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, com.aumakua.app.engine.MediaDownloader.RELATIVE_PATH)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = container.appContext.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values,
                ) ?: run { onDone(null); return@launch }
                container.appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                container.appContext.contentResolver.update(uri, values, null, null)
                onDone(uri.toString())
            } catch (t: Throwable) {
                onDone(null)
            }
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ArchiveViewModel(container) as T
        }
    }
}

@kotlinx.coroutines.ExperimentalCoroutinesApi
private fun <A, B, C, R> kotlinx.coroutines.flow.Flow<Triple<A, B, C>>.flatMapLatestCompat(
    transform: suspend (Triple<A, B, C>) -> kotlinx.coroutines.flow.Flow<R>,
): kotlinx.coroutines.flow.Flow<R> = flatMapLatest { transform(it) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArchiveScreen(container: AppContainer, onOpenProfile: (String) -> Unit = {}) {
    val vm: ArchiveViewModel = viewModel(factory = ArchiveViewModel.factory(container))
    val allItems by vm.items.collectAsStateWithLifecycle()
    val favorites by container.favorites.profiles.collectAsStateWithLifecycle()
    var favoritesOnly by remember { mutableStateOf(false) }
    val favoriteNames = favorites.map { it.username.lowercase(java.util.Locale.ROOT) }.toSet()
    val items = if (favoritesOnly) allItems.filter { it.pageUsername.lowercase(java.util.Locale.ROOT) in favoriteNames } else allItems
    val query by vm.query.collectAsStateWithLifecycle()
    val sortBy by vm.sortBy.collectAsStateWithLifecycle()
    val desc by vm.desc.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var selectionMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showSortMenu by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<ArchiveEntity?>(null) }
    detail?.let { entry ->
        var post by remember(entry.id) { mutableStateOf(com.aumakua.app.engine.PostInfo(entry.id, entry.shortcode,
            entry.url, runCatching { com.aumakua.app.engine.PostType.valueOf(entry.type) }.getOrDefault(com.aumakua.app.engine.PostType.POST),
            entry.caption, entry.takenAt, entry.receivedAt, entry.pageUsername, entry.pageUrl, entry.likeCount,
            entry.commentCount, entry.viewCount, entry.location,
            runCatching { org.json.JSONArray(entry.taggedUsers).let { a -> (0 until a.length()).map {
                com.aumakua.app.engine.TaggedUser(a.getJSONObject(it).getString("username")) } } }.getOrDefault(emptyList()),
            runCatching { org.json.JSONArray(entry.hashtags).let { a -> (0 until a.length()).map(a::getString) } }.getOrDefault(emptyList()),
            emptyList(), entry.thumbUrl)) }
        var loading by remember(entry.id) { mutableStateOf(true) }
        var loadError by remember(entry.id) { mutableStateOf(false) }
        LaunchedEffect(entry.id) {
            try { post = withContext(Dispatchers.IO) {
                val external = com.aumakua.app.engine.ServiceLinks.parse(entry.url)
                if (external != null) com.aumakua.app.engine.ArchiveDetails.external(post,
                    com.aumakua.app.engine.ExternalEngine.metadata(container.appContext, external))
                else com.aumakua.app.engine.ArchiveDetails.merge(post, container.sessionApi.resolveBrowserPost(post))
            } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { loadError = true }
            finally { loading = false }
        }
        AlertDialog(onDismissRequest = { detail = null }, title = { Text("@${entry.pageUsername}") },
            text = { Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                val previews = post.items.mapNotNull { it.imageUrl }.ifEmpty { listOfNotNull(post.thumbUrl) }
                previews.forEach { image -> AsyncImage(image, null, Modifier.fillMaxWidth().aspectRatio(1f),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
                if (loadError) Text(stringResource(R.string.error_network), style = MaterialTheme.typography.labelSmall)
                com.aumakua.app.ui.preview.DetailsContent(post, container.settings, context.resources.configuration.locales[0],
                    { caption -> (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("caption", caption)) },
                    { target -> runCatching { com.aumakua.app.ui.components.ExternalLinks.open(context, target) } },
                    onOpenProfile = { owner ->
                        if (com.aumakua.app.engine.ServiceLinks.parse(entry.url) != null)
                            runCatching { com.aumakua.app.ui.components.ExternalLinks.open(context, post.ownerUrl) }
                        else { detail = null; onOpenProfile(owner) }
                    },
                    extraActions = { modifier -> com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                        com.aumakua.app.engine.ThumbnailMedia.from(post), modifier) })
            } }, confirmButton = { TextButton({ detail = null }) { Text(stringResource(R.string.close)) } })
    }
    var confirmDelete by remember { mutableStateOf(false) }

    val sortLabels = mapOf(
        "received" to stringResource(R.string.archive_sort_received),
        "published" to stringResource(R.string.archive_sort_published),
        "page" to stringResource(R.string.archive_sort_page),
        "type" to stringResource(R.string.archive_sort_type),
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.archive_delete_selected)) },
            text = { Text(stringResource(R.string.archive_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(selected.toList())
                    selected = emptySet()
                    selectionMode = false
                    confirmDelete = false
                }) { Text(stringResource(R.string.yes)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (selectionMode) {
                        Text(stringResource(R.string.preview_selected_count, selected.size))
                    } else {
                        Text(stringResource(R.string.archive_title))
                    }
                },
                actions = {
                    if (selectionMode) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("archive-selection-actions")) {
                            com.aumakua.app.ui.components.SelectionActions(
                                { selected = items.map { it.id }.toSet() }, { selected = emptySet() },
                                selected.isNotEmpty(), modifier = Modifier.width(80.dp))
                            IconButton(onClick = { confirmDelete = true }, modifier = Modifier.size(40.dp)) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.delete),
                                )
                            }
                        }
                    } else {
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = stringResource(R.string.archive_sort_received),
                                )
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                            ) {
                                sortLabels.forEach { (key, label) ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                label +
                                                    if (sortBy == key) {
                                                        if (desc) " ↓" else " ↑"
                                                    } else {
                                                        ""
                                                    },
                                            )
                                        },
                                        onClick = {
                                            if (sortBy == key) vm.toggleDesc()
                                            else {
                                                vm.setSort(key)
                                                vm.desc.value = true
                                            }
                                            showSortMenu = false
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.archive_export)) },
                                    onClick = {
                                        showSortMenu = false
                                        vm.export { uri ->
                                            scope.launch {
                                                snackbar.showSnackbar(
                                                    context.getString(
                                                        if (uri != null) {
                                                            R.string.archive_exported
                                                        } else {
                                                            R.string.error_generic
                                                        },
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.setQuery(it) },
                placeholder = { Text(stringResource(R.string.archive_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { favoritesOnly = !favoritesOnly; selected = emptySet() },
                        modifier = Modifier.semantics { toggleableState = if (favoritesOnly) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }.testTag("archive-favorites-filter")) {
                        Icon(if (favoritesOnly) Icons.Default.Star else Icons.Outlined.StarBorder,
                            stringResource(R.string.favorites_title), tint = if (favoritesOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )

            if (items.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.Archive,
                    title = stringResource(R.string.archive_empty),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items, key = { it.id }) { entity ->
                        GridCell(
                            entity = entity,
                            selected = entity.id in selected,
                            onLongClick = {
                                selectionMode = true
                                selected =
                                    if (entity.id in selected) selected - entity.id
                                    else selected + entity.id
                            },
                            onClick = {
                                if (selectionMode) {
                                    selected =
                                        if (entity.id in selected) selected - entity.id
                                        else selected + entity.id
                                } else detail = entity
                            },
                        )
                    }
                }

            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCell(
    entity: ArchiveEntity,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        if (entity.thumbUrl != null) {
            AsyncImage(
                model = entity.thumbUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(0.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
        androidx.compose.material3.Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
            Text("@${entity.pageUsername}", Modifier.padding(4.dp), style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRow(
    entity: ArchiveEntity,
    container: AppContainer,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    val cal = container.settings.calendarType
    Card(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp)),
            ) {
                entity.thumbUrl?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "@${entity.pageUsername}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    DateTimeFormat.formatDate(entity.takenAt?.let { it * 1000 }, cal, locale) +
                        " · " +
                        stringResource(
                            when (entity.type) {
                                "REEL" -> R.string.archive_type_reel
                                "STORY" -> R.string.archive_type_story
                                "HIGHLIGHT" -> R.string.archive_type_highlight
                                else -> R.string.archive_type_post
                            },
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!entity.caption.isNullOrBlank()) {
                    Text(
                        entity.caption,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
