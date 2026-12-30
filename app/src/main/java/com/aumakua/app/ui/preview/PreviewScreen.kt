@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.aumakua.app.ui.preview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.ui.components.EmptyState
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.core.DateTimeFormat
import com.aumakua.app.core.AppError
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    container: AppContainer,
    url: String,
    onOpenLogin: () -> Unit,
    onOpenMonitorPrefilled: (String) -> Unit,
    onDownloadStarted: () -> Unit,
    onSearch: (String) -> Unit = {},
    onBack: () -> Unit = {},
) {
    val vm: PreviewViewModel = viewModel(factory = PreviewViewModel.factory(container, url))
    val state by vm.state.collectAsStateWithLifecycle()
    val started by vm.started.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectionMode by vm::selectionMode
    var selected by vm::selected
    var zipMode by vm::zipMode
    var showDetails by remember { mutableStateOf(true) }
    var qualityOpen by remember(url) { mutableStateOf(false) }
    var qualityChoices by vm::qualityChoices
    var privateOwnerOpen by remember(url) { mutableStateOf(false) }
    var privateOwner by remember(url) { mutableStateOf("") }
    var showQualityNote by remember { mutableStateOf(false) }
    var showAccountChoice by remember { mutableStateOf(false) }
    if (showAccountChoice) com.aumakua.app.ui.login.LoginAccessChoice(onUseAccount = {
        container.settings.publicAccountUserId = container.session.userId()
        showAccountChoice = false; vm.load(force = true)
    }, onKeepGuest = { showAccountChoice = false })

    LaunchedEffect(url) { vm.load() }
    com.aumakua.app.ui.components.PageReloadEffect(state is PreviewViewModel.State.Loading) { vm.load(force = true) }
    LaunchedEffect(url, state is PreviewViewModel.State.Loaded) {
        val loaded = state as? PreviewViewModel.State.Loaded
        if (loaded != null) showDetails = loaded.post.type != com.aumakua.app.engine.PostType.HIGHLIGHT
    }
    LaunchedEffect(started) {
        if (started) { vm.acknowledgeStarted(); onDownloadStarted() }
    }

    val copyCaptionLabel = stringResource(R.string.preview_copy_caption)
    val copiedLabel = stringResource(R.string.preview_caption_copied)
    val startedLabel = stringResource(R.string.preview_started)

    val qualityItems = (state as? PreviewViewModel.State.Loaded)?.post?.items.orEmpty().filter { it.isVideo }
    if (qualityOpen) VideoQualityDialog(qualityItems.map { item ->
        QualityEntry(item.index.toString(), "#${item.index}", item.videoVariants.map { variant ->
            if (variant.width > 0 && variant.height > 0) minOf(variant.width, variant.height)
            else maxOf(variant.width, variant.height)
        }.filter { it > 0 })
    }, qualityChoices, { id, edge -> qualityChoices = qualityChoices + (id to edge) }, { qualityOpen = false })
    com.aumakua.app.ui.theme.GlassPage(stringResource(R.string.preview_title), onBack,
        onSearch = onSearch, searchQuery = url,
        actions = if (qualityItems.isNotEmpty()) ({
            IconButton(onClick = { qualityOpen = true }) { Icon(Icons.Default.Settings, stringResource(R.string.video_quality)) }
        }) else null,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val s = state) {
                is PreviewViewModel.State.Loading -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                is PreviewViewModel.State.Failed -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    EmptyState(
                    icon = Icons.Default.Refresh,
                    title = stringResource(
                        when (s.error.messageKey) {
                            "err_invalid_link" -> R.string.err_invalid_link
                            "err_private" -> R.string.err_private
                            "err_deleted" -> R.string.err_deleted
                            "err_not_found" -> R.string.err_not_found
                            "err_login_required" -> R.string.err_login_required
                            "err_public_access_blocked" -> R.string.err_public_access_blocked
                            "err_rate_limited" -> R.string.err_rate_limited
                            "err_expired_story" -> R.string.err_expired_story
                            "login_challenge" -> R.string.login_challenge
                            "error_network" -> R.string.error_network
                            else -> R.string.err_unknown
                        },
                    ),
                    subtitle = null,
                    modifier = Modifier.padding(top = 48.dp),
                )

                    com.aumakua.app.ui.components.ReloadButton(onClick = { vm.load(force = true) })
                    if (!container.session.isLoggedIn() && (s.error == AppError.LoginRequired || s.error == AppError.Challenge)) {
                        Button(onClick = onOpenLogin) { Text(stringResource(R.string.login_button)) }
                    } else if (container.session.isLoggedIn() && !container.publicAccountMode() &&
                        (s.error == AppError.PrivateContent || s.error == AppError.LoginRequired)) {
                        Text(stringResource(R.string.login_access_summary))
                        Button(onClick = { showAccountChoice = true }) { Text(stringResource(R.string.login_access_accept)) }
                    } else if (s.error == AppError.LoginRequired || s.error == AppError.Challenge) {
                        Button(onClick = onOpenLogin) { Text(stringResource(R.string.login_button)) }
                    }
                    if (container.session.isLoggedIn() && com.aumakua.app.engine.LinkParser.parse(url) is com.aumakua.app.engine.LinkParser.Parsed.Post &&
                        s.error !in listOf(AppError.Network, AppError.RateLimited, AppError.Challenge)) {
                        if (!privateOwnerOpen && s.error != AppError.PrivateContent) TextButton({ privateOwnerOpen = true }) {
                            Text(stringResource(R.string.private_owner_label))
                        }
                        if (privateOwnerOpen || s.error == AppError.PrivateContent) {
                        Text(stringResource(R.string.private_owner_hint), style = MaterialTheme.typography.bodySmall)
                        androidx.compose.material3.OutlinedTextField(privateOwner, { privateOwner = it },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(stringResource(R.string.private_owner_label)) })
                        OutlinedButton(onClick = { vm.loadPrivate(privateOwner) }, enabled = privateOwner.isNotBlank()) {
                            Text(stringResource(R.string.private_owner_verify))
                        }
                        }
                    }
                }

                is PreviewViewModel.State.ProfileRedirect -> EmptyState(
                    icon = Icons.Default.VideoLibrary,
                    title = stringResource(R.string.monitor_username_hint),
                    subtitle = "@" + s.username,
                    modifier = Modifier.padding(top = 48.dp),
                )

                is PreviewViewModel.State.Loaded -> LoadedContent(
                    post = s.post,
                    initialItem = com.aumakua.app.engine.LinkParser.initialItem(url, s.post.items),
                    requestedItemUnavailable = s.requestedItemUnavailable,
                    container = container,
                    selectionMode = selectionMode,
                    selected = selected,
                    zipMode = zipMode,
                    showDetails = showDetails,
                    onSelectAll = { selectionMode = true; selected = s.post.items.map { it.index }.toSet() },
                    onClearSelection = { selectionMode = false; selected = emptySet() },
                    onLongPress = { idx ->
                        selectionMode = true
                        selected = if (idx in selected) selected - idx else selected + idx
                    },
                    onTap = { idx ->
                        selectionMode = true
                        selected = if (idx in selected) selected - idx else selected + idx
                    },
                    onToggleZip = { zipMode = it },
                    onToggleDetails = { showDetails = !showDetails },
                    onCopyCaption = { caption ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("caption", caption))
                        scope.launch { snackbar.showSnackbar(copiedLabel) }
                    },
                    onOpenProfile = onSearch,
                    onOpenUrl = { u ->
                        runCatching {
                            com.aumakua.app.ui.components.ExternalLinks.open(context, u)
                        }
                    },
                    onDownload = {
                        vm.download(s.post, selected, zipMode, qualityChoices)
                        scope.launch { snackbar.showSnackbar(startedLabel) }
                    },
                )
            }
        }

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { SnackbarHost(snackbar) }
        // Profile links route to the profile browser.
        if (state is PreviewViewModel.State.ProfileRedirect) {
            LaunchedEffect(state) {
                val username = (state as PreviewViewModel.State.ProfileRedirect).username
                onOpenMonitorPrefilled(username)
            }
        }
    }
}

@Composable
internal fun LoadedContent(
    post: PostInfo,
    initialItem: Int?,
    requestedItemUnavailable: Boolean,
    container: AppContainer,
    selectionMode: Boolean,
    selected: Set<Int>,
    zipMode: Boolean,
    showDetails: Boolean,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onLongPress: (Int) -> Unit,
    onTap: (Int) -> Unit,
    onToggleZip: (Boolean) -> Unit,
    onToggleDetails: () -> Unit,
    onCopyCaption: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onDownload: () -> Unit,
) {
    val settings = container.settings
    val locale = LocalContext.current.resources.configuration.locales[0]

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (requestedItemUnavailable) Text(stringResource(R.string.preview_linked_item_unavailable), color = MaterialTheme.colorScheme.error)
            com.aumakua.app.ui.components.SelectionActions(onSelectAll, onClearSelection, selected.isNotEmpty())
            BoxWithConstraints(Modifier.fillMaxWidth().testTag("preview-media-grid-container")) {
            val rows = (post.items.size + 2) / 3
            val tileSide = (maxWidth - 12.dp) / 3
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        tileSide * rows + 6.dp * (rows - 1).coerceAtLeast(0),
                    ),
                userScrollEnabled = false,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(post.items, key = { it.index }) { item ->
                    val isSelected = item.index in selected
                    val bringIntoView = remember { BringIntoViewRequester() }
                    LaunchedEffect(initialItem) {
                        if (item.index == initialItem) {
                            androidx.compose.runtime.withFrameNanos { }
                            bringIntoView.bringIntoView()
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .bringIntoViewRequester(bringIntoView)
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = { onTap(item.index) },
                                onLongClick = { onLongPress(item.index) },
                            ),
                    ) {
                        if (item.imageUrl != null) {
                            AsyncImage(
                                model = item.imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Default.VideoLibrary, contentDescription = null)
                            }
                        }
                        if (item.isVideo) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.preview_type_video),
                                tint = Color.White,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(36.dp)
                                    .background(
                                        Color.Black.copy(alpha = 0.35f),
                                        RoundedCornerShape(50),
                                    ),
                            )
                        }
                        Text(
                            stringResource(
                                R.string.preview_item_of,
                                item.index,
                                post.items.size,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp)
                                .background(
                                    Color.Black.copy(alpha = 0.45f),
                                    RoundedCornerShape(6.dp),
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        if (isSelected) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(24.dp),
                            )
                        }
                    }
                }
            }

            }
            PostEngagementRow(post, settings.showStats, onOpenUrl)

            // ---- Details (expandable) ----
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
                    ?: MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.preview_details),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        TextButton(onClick = onToggleDetails) {
                            Text(
                                if (showDetails) "▲" else "▼",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    if (showDetails) {
                        DetailsContent(
                            post = post,
                            settings = settings,
                            locale = locale,
                            onCopyCaption = onCopyCaption,
                            onOpenUrl = onOpenUrl,
                            onOpenProfile = onOpenProfile,
                            showHeading = false,
                            showEngagement = false,
                            extraActions = { actionModifier -> com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                                com.aumakua.app.engine.ThumbnailMedia.from(post), modifier = actionModifier) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // ---- Bottom action bar ----
        Surface(color = Color.Transparent, tonalElevation = 0.dp) {
            Column(Modifier.padding(12.dp)) {
                if (post.items.size > 1) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !zipMode,
                            onClick = { onToggleZip(false) },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                        ) { Text(stringResource(R.string.preview_mode_files)) }
                        SegmentedButton(
                            selected = zipMode,
                            onClick = { onToggleZip(true) },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                        ) { Text(stringResource(R.string.preview_mode_zip)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = onDownload,
                    enabled = post.items.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (selected.isNotEmpty()) {
                            stringResource(R.string.preview_download_selected) + " (${selected.size})"
                        } else {
                            stringResource(R.string.preview_download_all)
                        },
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun DetailsContent(
    post: PostInfo,
    settings: SettingsRepository,
    locale: Locale,
    onCopyCaption: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenProfile: (String) -> Unit = {},
    showHeading: Boolean = true,
    showEngagement: Boolean = true,
    extraActions: @Composable (Modifier) -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showHeading) Text(stringResource(R.string.preview_details), style = MaterialTheme.typography.labelLarge)
        if (showEngagement) PostEngagementRow(post, settings.showStats, onOpenUrl)
        if (!post.caption.isNullOrBlank()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(post.caption, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = { onCopyCaption(post.caption) },
                    modifier = Modifier.size(40.dp).testTag("details-copy-caption")) {
                    Icon(Icons.Default.ContentCopy, stringResource(R.string.preview_copy_caption), Modifier.size(20.dp))
                }
            }
        }

        val tz = java.util.TimeZone.getDefault()
        val cal = settings.calendarType
        DetailRow(
            stringResource(
                R.string.preview_published,
                DateTimeFormat.format(post.takenAt?.let { it * 1000 }, cal, locale, tz),
            ),
        )
        DetailRow(
            stringResource(
                R.string.preview_received,
                DateTimeFormat.format(post.receivedAt, cal, locale, tz),
            ),
        )
        post.mediaId?.let { DetailRow(stringResource(R.string.preview_post_id, it)) }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("details-action-container"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (post.ownerUsername.isNotBlank()) OutlinedButton(onClick = { onOpenProfile(post.ownerUsername) },
                    modifier = Modifier.heightIn(min = 40.dp).testTag("details-account-action"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.preview_username_action), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                }
                if (post.permalink.isNotBlank()) OutlinedButton(onClick = { onOpenUrl(post.permalink) },
                    modifier = Modifier.heightIn(min = 40.dp).testTag("details-open-action"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.preview_open_post), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                }
                extraActions(Modifier.heightIn(min = 40.dp))
            }
        }

        post.location?.takeIf { it.isNotBlank() }?.let {
            DetailRow(stringResource(R.string.preview_location, it))
        }

        if (post.collaborators.isNotEmpty()) {
            Text(stringResource(R.string.preview_collaborators,
                post.collaborators.joinToString(", ") { "@" + it }),
                Modifier.testTag("details-collaborators"), style = MaterialTheme.typography.bodySmall)
        }

        if (post.taggedUsers.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.preview_tagged,
                    post.taggedUsers.joinToString(", ") { "@" + it.username },
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (post.hashtags.isNotEmpty()) {
            Text(
                stringResource(R.string.preview_hashtags),
                style = MaterialTheme.typography.labelMedium,
            )
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                post.hashtags.forEach { tag ->
                    FilterChip(selected = false, onClick = {}, label = { Text(tag, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                }
            }
        }
    }
}

@Composable
private fun DetailRow(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun PostEngagementRow(post: PostInfo, showStats: Boolean, onOpenUrl: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("post-engagement-row"), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showStats) {
            Icon(Icons.Outlined.FavoriteBorder, stringResource(R.string.preview_likes, post.likeCount?.toString() ?: "—"), Modifier.size(20.dp))
            Text(post.likeCount?.toString() ?: "—", style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Outlined.ChatBubbleOutline, stringResource(R.string.preview_comments, post.commentCount?.toString() ?: "—"), Modifier.size(20.dp))
            Text(post.commentCount?.toString() ?: "—", style = MaterialTheme.typography.labelMedium)
        }
        if (post.ownerUsername.isNotBlank()) TextButton(onClick = { onOpenUrl("https://www.instagram.com/${post.ownerUsername}/") },
            modifier = Modifier.testTag("preview-instagram-owner"), contentPadding = PaddingValues(horizontal = 2.dp)) {
            Text("@${post.ownerUsername}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
    }
}
