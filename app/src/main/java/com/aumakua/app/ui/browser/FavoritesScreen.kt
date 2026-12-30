package com.aumakua.app.ui.browser

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Sort
import com.aumakua.app.data.FavoritesRepository
import com.aumakua.app.ui.components.FavoriteCategoryRow
import com.aumakua.app.ui.components.FavoriteCategoriesDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.theme.GlassPage
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoritesScreen(container: AppContainer, onBack: () -> Unit, onProfile: (String) -> Unit) {
    val snapshot by container.favorites.state.collectAsStateWithLifecycle()
    var category by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val categoryScroll = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var expanded by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var manager by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(container.settings.favoritesSort) }
    var sortingMetadata by remember { mutableStateOf(false) }
    var metadataError by remember { mutableStateOf<com.aumakua.app.core.AppError?>(null) }
    var selectedProfiles by remember { mutableStateOf(emptySet<String>()) }
    var movePicker by remember { mutableStateOf(false) }
    var moveConfirm by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var moveDestination by remember { mutableStateOf<String?>(null) }
    var moveDestinationChosen by remember { mutableStateOf(false) }

    LaunchedEffect(snapshot.categories, category) {
        if (category != null && category != "*" && snapshot.categories.none { it.id == category }) category = null
    }
    val profiles = remember(snapshot, category, sort) {
        FavoritesRepository.sorted(snapshot.profiles.filter {
            category == "*" || (category == null && it.categories.isEmpty()) || category in it.categories
        }, sort, category)
    }
    LaunchedEffect(profiles) {
        val visible = profiles.map { it.username.lowercase(Locale.ROOT) }.toSet()
        selectedProfiles = selectedProfiles intersect visible
    }
    LaunchedEffect(sort) {
        if (sort != FavoritesRepository.Sort.FOLLOWERS) return@LaunchedEffect
        sortingMetadata = true
        metadataError = null
        try {
            for (favorite in snapshot.profiles.filter { it.followers == null }) {
                try {
                    val profile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val initial = container.sessionApi.profileByUsername(favorite.username)
                        if (initial.followerCount != null) initial else container.sessionApi.enrichProfile(initial)
                    }
                    container.favorites.updateMetadata(favorite.username, profile.followerCount)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { metadataError = com.aumakua.app.core.AppError.fromThrowable(e); break }
            }
        } finally { sortingMetadata = false }
    }
    if (manager) FavoriteCategoriesDialog(container.favorites, null) { manager = false }
    val sortLabels = listOf(R.string.sort_newest, R.string.sort_oldest, R.string.sort_az, R.string.sort_za, R.string.sort_followers)

    if (movePicker) AlertDialog(onDismissRequest = { movePicker = false },
        title = { Text(stringResource(R.string.favorites_move_title)) },
        text = {
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                snapshot.categories.forEach { target ->
                    Row(Modifier.fillMaxWidth().clickable {
                        moveDestination = target.id; moveDestinationChosen = true
                    }.testTag("favorites-move-target-${target.id}"), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(moveDestinationChosen && moveDestination == target.id, {
                            moveDestination = target.id; moveDestinationChosen = true
                        })
                        Text(target.name)
                    }
                }
                Row(Modifier.fillMaxWidth().clickable {
                    moveDestination = null; moveDestinationChosen = true
                }.testTag("favorites-move-target-uncategorized"), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(moveDestinationChosen && moveDestination == null, {
                        moveDestination = null; moveDestinationChosen = true
                    })
                    Text(stringResource(if (category != null && category != "*")
                        R.string.favorites_move_remove_category else R.string.favorites_move_uncategorized))
                }
            }
        },
        confirmButton = { TextButton(enabled = moveDestinationChosen, onClick = {
            movePicker = false; moveConfirm = true
        }, modifier = Modifier.testTag("favorites-move-next")) { Text(stringResource(R.string.favorites_move)) } },
        dismissButton = { TextButton({ movePicker = false }) { Text(stringResource(R.string.cancel)) } })

    if (moveConfirm) {
        val targetName = if (moveDestination == null) stringResource(if (category != null && category != "*")
            R.string.favorites_move_remove_category else R.string.favorites_move_uncategorized)
            else snapshot.categories.firstOrNull { it.id == moveDestination }?.name.orEmpty()
        AlertDialog(onDismissRequest = { moveConfirm = false }, title = { Text(stringResource(R.string.favorites_move_title)) },
            text = { Text(stringResource(R.string.favorites_move_confirm, selectedProfiles.size, targetName)) },
            confirmButton = { TextButton(onClick = {
                container.favorites.moveProfiles(selectedProfiles, moveDestination, category?.takeUnless { it == "*" })
                selectedProfiles = emptySet(); moveConfirm = false
            }, modifier = Modifier.testTag("favorites-move-yes")) { Text(stringResource(R.string.yes)) } },
            dismissButton = { TextButton(onClick = { moveConfirm = false }, modifier = Modifier.testTag("favorites-move-no")) {
                Text(stringResource(R.string.no))
            } })
    }

    if (deleteConfirm) AlertDialog(onDismissRequest = { deleteConfirm = false },
        title = { Text(stringResource(R.string.favorites_delete_selected)) },
        text = { Text(stringResource(R.string.favorites_delete_confirm, selectedProfiles.size)) },
        confirmButton = { TextButton(onClick = {
            container.favorites.removeProfiles(selectedProfiles)
            selectedProfiles = emptySet(); deleteConfirm = false
        }, modifier = Modifier.testTag("favorites-delete-yes")) { Text(stringResource(R.string.yes)) } },
        dismissButton = { TextButton(onClick = { deleteConfirm = false }, modifier = Modifier.testTag("favorites-delete-no")) {
            Text(stringResource(R.string.no))
        } })

    GlassPage(stringResource(R.string.favorites_title), onBack, "favorites-back",
        titleStyle = MaterialTheme.typography.titleLarge,
        titleContent = {
            Box {
                Row(Modifier.clickable { expanded = true }.testTag("favorites-category-select"), verticalAlignment = Alignment.CenterVertically) {
                    Text(snapshot.categories.firstOrNull { it.id == category }?.name ?: stringResource(if (category == "*") R.string.favorites_title else R.string.favorites_uncategorized),
                        Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Default.ArrowDropDown, stringResource(R.string.categories_title))
                }
                DropdownMenu(expanded, { expanded = false }, modifier = Modifier.widthIn(min = 240.dp, max = 320.dp).heightIn(max = 420.dp)) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.favorites_all, snapshot.profiles.size)) },
                        onClick = { category = "*"; selectedProfiles = emptySet(); expanded = false },
                        modifier = Modifier.testTag("favorites-category-all"))
                    DropdownMenuItem(text = { Text(stringResource(R.string.favorites_uncategorized)) },
                        onClick = { category = null; selectedProfiles = emptySet(); expanded = false },
                        modifier = Modifier.testTag("favorites-category-uncategorized"))
                    snapshot.categories.forEach { item ->
                        FavoriteCategoryRow(item, snapshot.profiles, {
                            category = item.id; selectedProfiles = emptySet(); expanded = false
                        }, modifier = Modifier.testTag("favorites-category-${item.id}"))
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.category_manage)) },
                        onClick = { expanded = false; manager = true }, modifier = Modifier.testTag("favorites-manage-categories"))
                }
            }
        },
        actions = {
            Box {
                IconButton({ sortOpen = true }, Modifier.testTag("favorites-sort")) { Icon(Icons.Default.Sort, stringResource(R.string.sort_title)) }
                DropdownMenu(sortOpen, { sortOpen = false }, modifier = Modifier.testTag("favorites-sort-menu")) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.favorites_edit)) },
                        onClick = { sortOpen = false; manager = true },
                        modifier = Modifier.testTag("favorites-sort-edit"),
                    )
                    HorizontalDivider()
                    FavoritesRepository.Sort.entries.forEachIndexed { index, value ->
                        DropdownMenuItem(
                            text = { Text(stringResource(sortLabels[index])) },
                            onClick = { sort = value; container.settings.favoritesSort = value; sortOpen = false },
                            modifier = Modifier.testTag("favorites-sort-$value"),
                        )
                    }
                }
            }
        }) { padding ->
        categoryScroll.SaveableStateProvider(category ?: "__default_favorites") {
            Column(Modifier.fillMaxSize()) {
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f).testTag("favorites-grid"),
                    contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (sortingMetadata) item(span = { GridItemSpan(maxLineSpan) }) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    metadataError?.let { error -> item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(com.aumakua.app.ui.components.errorMessage(error), color = MaterialTheme.colorScheme.error)
                    } }
                    if (profiles.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(stringResource(R.string.favorites_empty), style = MaterialTheme.typography.bodyMedium)
                    }
                    items(profiles, key = { it.username.lowercase(Locale.ROOT) }) { profile ->
                        val key = profile.username.lowercase(Locale.ROOT)
                        val selected = key in selectedProfiles
                        Card(Modifier.fillMaxWidth().testTag("favorite-profile-${profile.username}")
                            .combinedClickable(onClick = {
                                if (selectedProfiles.isNotEmpty()) selectedProfiles = if (selected) selectedProfiles - key else selectedProfiles + key
                                else onProfile(profile.username)
                            }, onLongClick = { selectedProfiles = selectedProfiles + key }),
                            shape = RoundedCornerShape(4.dp)) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box {
                                    AsyncImage(profile.avatar, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape),
                                        contentScale = ContentScale.Crop)
                                    if (selectedProfiles.isNotEmpty()) Checkbox(selected, { checked ->
                                        selectedProfiles = if (checked) selectedProfiles + key else selectedProfiles - key
                                    }, Modifier.align(Alignment.TopEnd).testTag("favorite-select-${profile.username}"))
                                }
                                if (sort == FavoritesRepository.Sort.FOLLOWERS) Text(
                                    profile.followers?.let { java.text.NumberFormat.getIntegerInstance().format(it) } ?: "—",
                                    style = MaterialTheme.typography.labelSmall)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
                                Text(profile.username, Modifier.fillMaxWidth().heightIn(min = 36.dp), maxLines = 2,
                                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                if (selectedProfiles.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().testTag("favorites-selection-bar")) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.favorites_selected_count, selectedProfiles.size),
                            Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { moveDestination = null; moveDestinationChosen = false; movePicker = true },
                                modifier = Modifier.weight(1f).testTag("favorites-selection-move")) {
                                Text(stringResource(R.string.favorites_move))
                            }
                            OutlinedButton(onClick = { deleteConfirm = true },
                                modifier = Modifier.weight(1f).testTag("favorites-selection-delete")) {
                                Text(stringResource(R.string.favorites_delete_selected))
                            }
                            TextButton(onClick = { selectedProfiles = emptySet() }, modifier = Modifier.testTag("favorites-selection-cancel")) {
                                Text(stringResource(R.string.favorites_cancel_selection))
                            }
                        }
                    }
                }
            }
        }
    }
}
