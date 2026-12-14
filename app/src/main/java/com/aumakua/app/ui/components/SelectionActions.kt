package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.aumakua.app.R

/** Compact, non-overlapping 40dp targets; physical right edge in both languages. */
@Composable
fun SelectionActions(onSelectAll: () -> Unit, onClear: () -> Unit, hasSelection: Boolean,
                     modifier: Modifier = Modifier, enabled: Boolean = true) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr,
        LocalMinimumInteractiveComponentSize provides 40.dp) {
        Row(modifier.fillMaxWidth().testTag("selection-actions"), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onSelectAll, enabled = enabled, modifier = Modifier.size(40.dp).testTag("selection-all")) {
                Icon(Icons.Outlined.CheckBoxOutlineBlank, stringResource(R.string.select_all), Modifier.size(18.dp))
            }
            IconButton(onClick = onClear, enabled = enabled && hasSelection, modifier = Modifier.size(40.dp).testTag("selection-clear")) {
                Icon(Icons.Default.Close, stringResource(R.string.clear_selection), Modifier.size(18.dp))
            }
        }
    }
}
