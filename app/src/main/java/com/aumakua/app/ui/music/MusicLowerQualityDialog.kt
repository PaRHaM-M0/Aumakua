package com.aumakua.app.ui.music

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.aumakua.app.R

/** Lower audio tiers are never selected silently; this dialog is the explicit user gate. */
@Composable
internal fun MusicLowerQualityDialog(
    kbps: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_lower_quality_title)) },
        text = { Text(stringResource(R.string.music_lower_quality_message, kbps)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.music_lower_quality_download, kbps))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
