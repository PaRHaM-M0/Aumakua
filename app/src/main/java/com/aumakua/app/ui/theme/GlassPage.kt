package com.aumakua.app.ui.theme

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aumakua.app.R

/** Records only scrollable content, never the glass controls themselves (no feedback loop).
 * Callers apply padding INSIDE their scroll content so it can pass behind the toolbar. */
@Composable
fun GlassPage(title: String, onBack: () -> Unit, backTag: String = "page-back",
              actions: (@Composable () -> Unit)? = null,
              onSearch: ((String) -> Unit)? = null, searchQuery: String = title,
              titleStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium,
              titleContent: (@Composable () -> Unit)? = null,
              content: @Composable (PaddingValues) -> Unit) {
    val backdrop = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
            .drawWithContent {
                backdrop.record { this@drawWithContent.drawContent() }
                drawLayer(backdrop)
            }) {
            content(PaddingValues(start = 20.dp, end = 20.dp, top = 88.dp, bottom = 24.dp))
        }
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassBackdrop(backdrop, origin, Modifier.size(52.dp)) {
                IconButton(onBack, Modifier.fillMaxSize().testTag(backTag)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onSurface)
                }
            }
            GlassBackdrop(backdrop, origin, Modifier.weight(1f).height(52.dp)) {
                if (titleContent != null) Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) { titleContent() }
                else if (onSearch != null) com.aumakua.app.ui.components.SearchTitle(title, searchQuery, onSearch,
                    Modifier.align(Alignment.CenterStart).padding(horizontal = 20.dp))
                else Text(title, Modifier.align(Alignment.CenterStart).padding(horizontal = 20.dp),
                    style = titleStyle, color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions?.let { action ->
                GlassBackdrop(backdrop, origin, Modifier.size(52.dp)) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { action() }
                }
            }
        }
    }
}
