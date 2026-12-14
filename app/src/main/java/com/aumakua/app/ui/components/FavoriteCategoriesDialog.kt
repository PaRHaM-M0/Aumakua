package com.aumakua.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.data.FavoritesRepository

@Composable
fun FavoriteCategoryRow(category: FavoritesRepository.Category, profiles: List<FavoritesRepository.Profile>,
                        onClick: () -> Unit, selected: Boolean? = null) {
    val members = remember(profiles, category.id) { profiles.filter { category.id in it.categories } }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(Modifier.size(44.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            AsyncImage(members.minByOrNull { it.categoryAddedAt[category.id] ?: it.addedAt }?.avatar, null,
                Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        }
        Text(category.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(members.size.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (selected != null) Checkbox(selected, null)
    }
}

/** Local-only selection: no network/image completion or fsync is awaited to save. */
@Composable
fun FavoriteCategoriesDialog(repository: FavoritesRepository, profile: FavoritesRepository.Profile?, onDismiss: () -> Unit) {
    val snapshot by repository.state.collectAsStateWithLifecycle()
    var create by remember { mutableStateOf(profile == null) }
    var name by remember { mutableStateOf("") }
    val saved = snapshot.profiles.firstOrNull { it.username.equals(profile?.username, true) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth().testTag("favorite-categories-dialog")) {
            Column(Modifier.padding(vertical = 12.dp)) {
                // Fixed physical-left close / physical-right add; half a 64dp row.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onDismiss, Modifier.size(32.dp).testTag("categories-close")) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                        Spacer(Modifier.weight(1f))
                        IconButton({ create = true }, Modifier.size(32.dp).testTag("category-create"), enabled = snapshot.categories.size < 200) {
                            Icon(Icons.Default.Add, stringResource(R.string.category_new))
                        }
                    }
                }
                if (snapshot.categories.isEmpty()) Text(stringResource(R.string.categories_empty), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(snapshot.categories, key = { it.id }) { category ->
                        FavoriteCategoryRow(category, snapshot.profiles, selected = saved?.categories?.contains(category.id) ?: false,
                            onClick = { if (profile != null) {
                                val current = repository.state.value.profiles.firstOrNull { it.username.equals(profile.username, true) }
                                repository.setCategory(profile, category.id, current?.categories?.contains(category.id) != true)
                            } })
                    }
                }
            }
        }
    }
    if (create) AlertDialog(onDismissRequest = { create = false; if (profile == null) onDismiss() }, title = { Text(stringResource(R.string.category_new)) },
        text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text(stringResource(R.string.category_name)) }, modifier = Modifier.testTag("category-name")) },
        confirmButton = { TextButton(enabled = name.isNotBlank() && snapshot.categories.size < 200, onClick = {
            val id = repository.createCategory(name)
            if (profile != null) repository.setCategory(profile, id, true)
            name = ""; create = false; if (profile == null) onDismiss()
        }, modifier = Modifier.testTag("category-save")) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton({ create = false; if (profile == null) onDismiss() }) { Text(stringResource(R.string.cancel)) } })
}
