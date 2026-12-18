package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.data.FavoritesRepository

/** One category-aware picker shared by Monitor and analysis. */
@Composable
fun FavoriteProfilePicker(repository: FavoritesRepository, onDismiss: () -> Unit,
    onPick: (FavoritesRepository.Profile) -> Unit) {
    val snapshot by repository.state.collectAsStateWithLifecycle()
    var category by remember { mutableStateOf("*") }
    var expanded by remember { mutableStateOf(false) }
    val profiles = snapshot.profiles.filter { category == "*" ||
        category == "" && it.categories.isEmpty() || category in it.categories }
    AlertDialog(onDismissRequest = onDismiss, title = {
        Box {
            TextButton({ expanded = true }) {
                Text(snapshot.categories.firstOrNull { it.id == category }?.name ?: stringResource(R.string.favorites_title))
                Icon(Icons.Default.ArrowDropDown, stringResource(R.string.categories_title))
            }
            DropdownMenu(expanded, { expanded = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.favorites_all, snapshot.profiles.size)) },
                    onClick = { category = "*"; expanded = false })
                DropdownMenuItem(text = { Text(stringResource(R.string.favorites_uncategorized)) },
                    onClick = { category = ""; expanded = false })
                snapshot.categories.forEach { item ->
                    DropdownMenuItem(text = { Text(item.name) }, onClick = { category = item.id; expanded = false })
                }
            }
        }
    }, text = {
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().heightIn(max = 420.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (profiles.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.favorites_empty)) }
            items(profiles, key = { it.username }) { profile ->
                Card(onClick = { onPick(profile) }) {
                    Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        AsyncImage(profile.avatar, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape), contentScale = ContentScale.Crop)
                        Text("@${profile.username}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } })
}
