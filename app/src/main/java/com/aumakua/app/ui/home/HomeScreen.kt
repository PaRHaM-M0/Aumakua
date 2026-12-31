package com.aumakua.app.ui.home

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import com.aumakua.app.R
import com.aumakua.app.SharedLinkHolder
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.LinkParser
import kotlinx.coroutines.flow.collectLatest

@Composable
fun HomeScreen(
    container: AppContainer,
    onPreview: (String) -> Unit,
    onCollections: () -> Unit,
    onBatch: () -> Unit,
    onOpenMonitor: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenDownloads: () -> Unit,
    onFavorites: () -> Unit = {},
    onMusicSearch: (String) -> Unit = {},
) {
    var musicMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    var linkValue by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver) {
        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    }
    var linkFocused by remember { mutableStateOf(false) }
    val link = linkValue.text
    val inputAction = HomeInputRouter.route(link, musicMode)
    fun replaceLink(value: String) {
        linkValue = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(0, value.length))
    }
    var clipboardHint by remember { mutableStateOf(false) }

    fun submitInput() {
        when (val action = inputAction) {
            is HomeInputRouter.Action.OpenLink -> onPreview(action.url)
            is HomeInputRouter.Action.SearchMusic -> onMusicSearch(action.query)
            HomeInputRouter.Action.Invalid -> Unit
        }
    }

    fun readClipboard(): String? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        if (clip != null && clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(context)?.toString() ?: return null
            if (LinkParser.extractUrl(text) != null || MusicInputLinkParser.parseAll(text).isNotEmpty()) return text
        }
        return null
    }

    fun refreshClipboard() {
        val text = readClipboard()
        clipboardHint = text != null && linkValue.text.isBlank()
        if (text != null && linkValue.text.isBlank()) {
            replaceLink(if (MusicInputLinkParser.parseAll(text).isNotEmpty()) text else LinkParser.extractUrl(text) ?: "")
        }
    }

    // Refresh clipboard suggestion when the screen resumes.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshClipboard()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { refreshClipboard() }
    LaunchedEffect(linkFocused) {
        if (linkFocused) {
            // Apply after the pointer's initial cursor placement, only on a new focus.
            androidx.compose.runtime.withFrameNanos { }
            linkValue = linkValue.copy(selection = androidx.compose.ui.text.TextRange(0, linkValue.text.length))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp)
            .padding(bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge,
                fontFamily = FontFamily(Font(R.font.damion_regular)), fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f).testTag("home-title"))
            com.aumakua.app.ui.components.FavoritesShortcutButton(onFavorites, tag = "home-favorites")
        }
        Text(stringResource(R.string.home_subtitle), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        InstagramDiscoverySection(container, onPreview, onOpenDownloads, query = "", tray = true)
        OutlinedTextField(
            value = linkValue,
            onValueChange = { next ->
                val extracted = if (MusicInputLinkParser.parseAll(next.text).isEmpty()) LinkParser.extractUrl(next.text) else null
                linkValue = if (extracted != null && extracted != next.text)
                    androidx.compose.ui.text.input.TextFieldValue(extracted, androidx.compose.ui.text.TextRange(extracted.length))
                else next
            },
            label = { Text(stringResource(if (musicMode) R.string.music_hint else R.string.home_link_hint)) },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
                if (focus.isFocused && !linkFocused) linkValue = linkValue.copy(
                    selection = androidx.compose.ui.text.TextRange(0, linkValue.text.length))
                linkFocused = focus.isFocused
            }.testTag("home-link"),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submitInput() }),
            trailingIcon = {
                IconButton(onClick = {
                    val text = readClipboard()
                    if (text != null) {
                        replaceLink(if (MusicInputLinkParser.parseAll(text).isNotEmpty()) text.trim()
                            else LinkParser.extractUrl(text) ?: text.trim())
                        clipboardHint = false
                    } else {
                        clipboardHint = true
                    }
                }) {
                    Icon(
                        Icons.Default.ContentPaste,
                        contentDescription = stringResource(R.string.home_paste),
                    )
                }
            },
        )

        if (!musicMode) InstagramDiscoverySection(container, onPreview, onOpenDownloads, query = link, tray = false)

        if (clipboardHint && link.isBlank()) {
            Text(
                stringResource(R.string.home_clipboard_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { submitInput() },
                modifier = Modifier.weight(1f).height(48.dp),
                enabled = inputAction != HomeInputRouter.Action.Invalid,
            ) {
                Icon(Icons.Default.Search, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(
                    if (inputAction is HomeInputRouter.Action.SearchMusic) R.string.music_search_action
                    else R.string.home_preview,
                ))
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBatch, modifier = Modifier.weight(1f).height(48.dp).testTag("home-batch")) {
                Icon(Icons.Default.Download, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.batch_title))
            }
            HomeMusicModeButton(musicMode, onToggle = { musicMode = !musicMode })
        }
        Text(stringResource(R.string.home_library), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 16.dp))
        Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Column {
                ShortcutCard(stringResource(R.string.saved_collections),
                    { Icon(Icons.Default.Archive, null, tint = MaterialTheme.colorScheme.primary) }, onCollections)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), modifier = Modifier.padding(start = 56.dp))
                ShortcutCard(stringResource(R.string.shortcut_downloads_label),
                    { Icon(Icons.Default.Download, null, tint = MaterialTheme.colorScheme.primary) }, onOpenDownloads)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), modifier = Modifier.padding(start = 56.dp))
                ShortcutCard(stringResource(R.string.shortcut_monitor),
                    { Icon(Icons.Default.Visibility, null, tint = MaterialTheme.colorScheme.primary) }, onOpenMonitor)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), modifier = Modifier.padding(start = 56.dp))
                ShortcutCard(stringResource(R.string.shortcut_archive),
                    { Icon(Icons.Default.Archive, null, tint = MaterialTheme.colorScheme.primary) }, onOpenArchive)
            }
        }
    }
}

@Composable
internal fun HomeMusicModeButton(musicMode: Boolean, onToggle: () -> Unit) {
    Surface(
        modifier = Modifier.size(48.dp).testTag("home-music-surface"),
        shape = androidx.compose.foundation.shape.CircleShape,
        color = if (musicMode) androidx.compose.ui.graphics.Color(0xFFFF7800) else
            if (MaterialTheme.colorScheme.background.luminance() < .5f) androidx.compose.ui.graphics.Color.Black
            else androidx.compose.ui.graphics.Color.White,
        border = androidx.compose.foundation.BorderStroke(.7.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        IconButton(onClick = onToggle, modifier = Modifier.fillMaxSize().testTag("home-music")) {
            Icon(androidx.compose.material.icons.Icons.Outlined.MusicNote, stringResource(R.string.music_mode),
                tint = if (musicMode) androidx.compose.ui.graphics.Color.Black else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun ShortcutCard(
    title: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxWidth().clickable(onClick = onClick), color = androidx.compose.ui.graphics.Color.Transparent) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
            )
        }
    }
}
