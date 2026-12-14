package com.aumakua.app.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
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
    val profiles by container.favorites.profiles.collectAsStateWithLifecycle()
    GlassPage(stringResource(R.string.favorites_title), onBack, "favorites-back",
        titleStyle = MaterialTheme.typography.titleLarge) { padding ->
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().testTag("favorites-grid"),
            contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
