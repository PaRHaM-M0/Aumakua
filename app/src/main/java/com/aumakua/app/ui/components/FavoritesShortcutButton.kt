package com.aumakua.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.aumakua.app.R

/** Shared Home/Monitor affordance for opening or selecting saved favorite profiles. */
@Composable
fun FavoritesShortcutButton(onClick: () -> Unit, modifier: Modifier = Modifier,
                            enabled: Boolean = true, tag: String? = null) {
    val tagged = if (tag == null) modifier else modifier.testTag(tag)
    val tint = if (MaterialTheme.colorScheme.background.luminance() < .5f)
        androidx.compose.ui.graphics.Color(0xFFFF6477) else MaterialTheme.colorScheme.primary
    IconButton(onClick, tagged, enabled = enabled) {
        Icon(Icons.Default.Star, stringResource(R.string.favorites_title), tint = tint)
    }
}
