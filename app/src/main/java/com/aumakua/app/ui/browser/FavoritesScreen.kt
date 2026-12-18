package com.aumakua.app.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val profiles = remember(snapshot, category, sort) {
        FavoritesRepository.sorted(snapshot.profiles.filter { category == "*" || (category == null && it.categories.isEmpty()) || category in it.categories }, sort, category)
    }
    if (manager) FavoriteCategoriesDialog(container.favorites, null) { manager = false }
    val sortLabels = listOf(R.string.sort_newest, R.string.sort_oldest, R.string.sort_az, R.string.sort_za, R.string.sort_followers)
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
                    DropdownMenuItem(text = { Text(stringResource(R.string.favorites_all, snapshot.profiles.size)) }, onClick = { category = "*"; expanded = false })
                    DropdownMenuItem(text = { Text(stringResource(R.string.favorites_uncategorized)) }, onClick = { category = null; expanded = false })
                    snapshot.categories.forEach { item ->
                        FavoriteCategoryRow(item, snapshot.profiles, { category = item.id; expanded = false })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.category_new)) }, onClick = { expanded = false; manager = true })
                }
            }
        },
        actions = {
            Box {
                IconButton({ sortOpen = true }, Modifier.testTag("favorites-sort")) { Icon(Icons.Default.Sort, stringResource(R.string.sort_title)) }
                DropdownMenu(sortOpen, { sortOpen = false }) {
                    FavoritesRepository.Sort.entries.forEachIndexed { index, value ->
                        DropdownMenuItem(text = { Text(stringResource(sortLabels[index])) }, onClick = { sort = value; container.settings.favoritesSort = value; sortOpen = false })
                    }
                }
            }
        }) { padding ->
        categoryScroll.SaveableStateProvider(category ?: "__default_favorites") {
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().testTag("favorites-grid"),
            contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sortingMetadata) item(span = { GridItemSpan(maxLineSpan) }) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            metadataError?.let { error -> item(span = { GridItemSpan(maxLineSpan) }) {
                Text(com.aumakua.app.ui.components.errorMessage(error), color = MaterialTheme.colorScheme.error)
            } }
            if (profiles.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.favorites_empty), style = MaterialTheme.typography.bodyMedium)
            }
            items(profiles, key = { it.username.lowercase(java.util.Locale.ROOT) }) { profile ->
                Card(Modifier.fillMaxWidth().testTag("favorite-profile-${profile.username}").clickable {
                    onProfile(profile.username)
                }, shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AsyncImage(profile.avatar, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape),
                            contentScale = ContentScale.Crop)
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
        }
    }
}
