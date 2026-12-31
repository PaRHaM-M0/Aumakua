package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.aumakua.app.R

@Composable
fun AvatarPreviewDialog(imageUrl: String?, onDismiss: () -> Unit, onDownload: () -> Unit,
                        downloadEnabled: Boolean, downloadContent: (@Composable () -> Unit)? = null) {
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true)) {
        BoxWithConstraints(Modifier.fillMaxSize().testTag("avatar-backdrop").clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center) {
        val contentWidth = minOf(maxWidth - 24.dp, maxHeight - 72.dp, 560.dp).coerceAtLeast(0.dp)
        Surface(Modifier.width(contentWidth).testTag("avatar-dialog").clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
            shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(6.dp)) {
                AsyncImage(imageUrl, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).testTag("avatar-dialog-image"),
                    contentScale = ContentScale.Fit)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxWidth().height(48.dp)) {
                        if (downloadContent != null) Box(Modifier.align(Alignment.Center).testTag("avatar-dialog-download")) { downloadContent() }
                        else TextButton(onDownload, enabled = downloadEnabled,
                            modifier = Modifier.align(Alignment.Center).testTag("avatar-dialog-download")) {
                            Text(stringResource(R.string.download_short))
                        }
                        IconButton(onDismiss, Modifier.align(Alignment.CenterEnd).testTag("avatar-dialog-close")) {
                            Icon(Icons.Default.Close, stringResource(R.string.close))
                        }
                    }
                }
            }
        }
        }
    }
}
