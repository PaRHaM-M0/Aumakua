package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.aumakua.app.R

/** One measured row: download actions share remaining width; selection never overlays them. */
@Composable
fun MediaDownloadActions(onZip: () -> Unit, onFiles: () -> Unit, onSelectAll: () -> Unit,
                         onClear: () -> Unit, hasSelection: Boolean, enabled: Boolean = true,
                         selectedCount: Int = 0, zipMode: Boolean? = null, onModeChange: ((Boolean) -> Unit)? = null) {
    var localZip by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val zip = zipMode ?: localZip
        DownloadModeControl(zip, { localZip = it; onModeChange?.invoke(it) }, enabled)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().testTag("media-download-actions"), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Button(onClick = { if (zip) onZip() else onFiles() }, enabled = enabled,
                    modifier = Modifier.weight(1f).testTag("media-download-start"), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(if (hasSelection) R.string.preview_download_selected else R.string.preview_download_all) + if (hasSelection) " ($selectedCount)" else "",
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                }
                SelectionActions(onSelectAll, onClear, hasSelection, Modifier.width(80.dp), enabled)
            }
        }
    }
}
