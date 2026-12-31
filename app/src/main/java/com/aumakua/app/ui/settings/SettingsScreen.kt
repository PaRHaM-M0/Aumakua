package com.aumakua.app.ui.settings

import coil.imageLoader
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aumakua.app.BuildConfig
import com.aumakua.app.R
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.components.SectionCard
import com.aumakua.app.work.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings get() = container.settings

    sealed class UpdateState {
        data object Idle : UpdateState()
        data object Checking : UpdateState()
        data object NoUpdate : UpdateState()
        data class Available(val release: UpdateChecker.Release) : UpdateState()
        data class Downloading(val percent: Int) : UpdateState()
        data class Ready(val apkPath: String, val release: UpdateChecker.Release) : UpdateState()
        data class Error(val messageKey: String) : UpdateState()
    }

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState

    val loggedInUsername = MutableStateFlow(container.session.username())

    /** Automatic check on screen open: at most once per 24 hours. */
    fun maybeAutoCheck() {
        val last = settings.lastUpdateCheckAt
        if (System.currentTimeMillis() - last < 24 * 60 * 60 * 1000L) return
        checkUpdate()
    }

    fun checkUpdate() {
        _updateState.value = UpdateState.Checking
        settings.lastUpdateCheckAt = System.currentTimeMillis()
        viewModelScope.launch {
            try {
                val release = withContext(Dispatchers.IO) {
                    UpdateChecker.latestRelease(BuildConfig.UPDATE_REPO)
                }
                withContext(Dispatchers.IO) {
                    UpdateChecker.compare(release, BuildConfig.VERSION_NAME)
                }.let { newer ->
                    _updateState.value = if (newer) {
                        UpdateState.Available(release)
                    } else {
                        UpdateState.NoUpdate
                    }
                }
            } catch (t: Throwable) {
                _updateState.value = UpdateState.Error(
                    if (t.message?.contains("404") == true) "err_not_found"
                    else "error_network",
                )
            }
        }
    }

    fun downloadUpdate(release: UpdateChecker.Release) {
        _updateState.value = UpdateState.Downloading(0)
        viewModelScope.launch {
            try {
                val dir = File(container.appContext.cacheDir, "updates").apply { mkdirs() }
                val target = File(dir, "Aumakua_update.apk")
                withContext(Dispatchers.IO) {
                    UpdateChecker.download(
                        repo = BuildConfig.UPDATE_REPO,
                        release = release,
                        target = target,
                        onProgress = { pct ->
                            _updateState.value = UpdateState.Downloading(pct)
                        },
                    )
                }
                // Verify checksum if the release provides one.
                val expected = release.sha256
                if (expected != null) {
                    val actual = withContext(Dispatchers.IO) { sha256Of(target) }
                    if (!actual.equals(expected, ignoreCase = true)) {
                        target.delete()
                        _updateState.value = UpdateState.Error("checksum_mismatch")
                        return@launch
                    }
                }
                // Verify the APK signer matches this app's expected certificate.
                if (BuildConfig.EXPECTED_SIGNER_SHA256.isNotBlank()) {
                    val info = container.appContext.packageManager.getPackageArchiveInfo(
                        target.absolutePath,
                        PackageManager.GET_SIGNING_CERTIFICATES,
                    )
                    val signer = info?.signingInfo?.apkContentsSigners?.firstOrNull()
                    if (signer != null) {
                        val digest = MessageDigest.getInstance("SHA-256")
                            .digest(signer.toByteArray())
                            .joinToString("") { "%02x".format(it) }
                        if (!digest.equals(BuildConfig.EXPECTED_SIGNER_SHA256, ignoreCase = true)) {
                            target.delete()
                            _updateState.value = UpdateState.Error("signer_mismatch")
                            return@launch
                        }
                    }
                }
                _updateState.value = UpdateState.Ready(target.absolutePath, release)
            } catch (t: Throwable) {
                _updateState.value = UpdateState.Error("error_network")
            }
        }
    }

    fun install(context: Context, path: String) {
        val file = File(path)
        if (!file.exists()) {
            _updateState.value = UpdateState.Error("error_generic")
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            _updateState.value = UpdateState.Error("install_blocked")
        }
    }

    fun logout() {
        viewModelScope.launch(Dispatchers.IO) {
            container.logout()
            loggedInUsername.value = null
        }
    }

    fun clearArchive(onDone: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            container.archiveRepo.clear()
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun factory(container: AppContainer) = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                SettingsViewModel(container) as T
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, coil.annotation.ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onThemeChanged: (SettingsRepository.ThemeMode) -> Unit,
    onOpenLogin: () -> Unit,
) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val settings = vm.settings
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val loggedInUsername by vm.loggedInUsername.collectAsStateWithLifecycle()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.loggedInUsername.value = container.session.username()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        vm.loggedInUsername.value = container.session.username()
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var accountMode by remember(loggedInUsername) { mutableStateOf(container.publicAccountMode()) }
    var confirmAccountMode by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var storage by remember { mutableStateOf<com.aumakua.app.work.StorageMaintenance.Usage?>(null) }
    var storageBusy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { storage = withContext(Dispatchers.IO) { com.aumakua.app.work.StorageMaintenance.usage(context) } }

    var theme by remember { mutableStateOf(settings.themeMode) }
    var language by remember { mutableStateOf(settings.language) }
    var calendar by remember { mutableStateOf(settings.calendarType) }
    var quality by remember { mutableStateOf(settings.defaultQuality) }
    var autoMeta by remember { mutableStateOf(settings.autoMetadata) }
    var notifyPost by remember { mutableStateOf(settings.notifyNewPost) }
    var notifyStory by remember { mutableStateOf(settings.notifyNewStory) }
    var confirmClearArchive by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.maybeAutoCheck() }

    if (confirmClearArchive) {
        AlertDialog(
            onDismissRequest = { confirmClearArchive = false },
            title = { Text(stringResource(R.string.settings_clear_archive)) },
            text = { Text(stringResource(R.string.settings_clear_archive_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearArchive {
                        confirmClearArchive = false
                        scope.launch {
                            snackbar.showSnackbar(context.getString(R.string.ok))
                        }
                    }
                }) { Text(stringResource(R.string.yes)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearArchive = false }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    if (confirmAccountMode) AlertDialog(
        onDismissRequest = { confirmAccountMode = false },
        title = { Text(stringResource(R.string.account_public_access_title)) },
        text = { Text(stringResource(R.string.account_public_access_risk)) },
        confirmButton = { TextButton(onClick = {
            container.session.userId()?.let { settings.publicAccountUserId = it; accountMode = true }
            confirmAccountMode = false
        }, enabled = loggedInUsername != null) { Text(stringResource(R.string.account_public_access_accept)) } },
        dismissButton = { TextButton(onClick = { confirmAccountMode = false }) { Text(stringResource(R.string.no)) } })

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(stringResource(R.string.login_logout)) },
            text = { Text(stringResource(R.string.login_logout_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.logout()
                    confirmLogout = false
                }) { Text(stringResource(R.string.yes)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    val tzLabel = stringResource(
        R.string.settings_timezone_system,
        java.util.TimeZone.getDefault().id,
    )

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .testTag("settings-scroll-content")
                .padding(16.dp)
                .padding(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // ---------- Appearance ----------
            SectionCard(stringResource(R.string.settings_section_appearance)) {
                SettingChoice(
                    label = stringResource(R.string.settings_theme),
                    options = listOf(
                        SettingsRepository.ThemeMode.SYSTEM to
                            stringResource(R.string.settings_theme_system),
                        SettingsRepository.ThemeMode.LIGHT to
                            stringResource(R.string.settings_theme_light),
                        SettingsRepository.ThemeMode.DARK to
                            stringResource(R.string.settings_theme_dark),
                    ),
                    selected = if (theme == SettingsRepository.ThemeMode.LIQUID_GLASS) SettingsRepository.ThemeMode.SYSTEM else theme,
                    onSelect = {
                        theme = it
                        settings.themeMode = it
                        onThemeChanged(it)
                    },
                )
                Spacer(Modifier.height(8.dp))
                SettingChoice(
                    label = stringResource(R.string.settings_language),
                    options = listOf(
                        SettingsRepository.Language.SYSTEM to
                            stringResource(R.string.settings_lang_system),
                        SettingsRepository.Language.FA to
                            stringResource(R.string.settings_lang_fa),
                        SettingsRepository.Language.EN to
                            stringResource(R.string.settings_lang_en),
                    ),
                    selected = language,
                    onSelect = {
                        language = it
                        settings.language = it
                        // Recreate to apply the locale immediately.
                        (context as? android.app.Activity)?.recreate()
                    },
                )
            }

            // ---------- Downloads ----------
            SectionCard(stringResource(R.string.settings_section_downloads)) {
                SettingChoice(
                    label = stringResource(R.string.settings_calendar),
                    options = listOf(
                        SettingsRepository.CalendarType.JALALI to
                            stringResource(R.string.settings_calendar_jalali),
                        SettingsRepository.CalendarType.GREGORIAN to
                            stringResource(R.string.settings_calendar_gregorian),
                    ),
                    selected = calendar,
                    onSelect = {
                        calendar = it
                        settings.calendarType = it
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tzLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                SettingDropdown(
                    label = stringResource(R.string.settings_default_quality),
                    options = listOf(
                        SettingsRepository.Quality.HIGHEST to stringResource(R.string.quality_highest),
                        SettingsRepository.Quality.MAX_1080 to stringResource(R.string.quality_max_1080),
                        SettingsRepository.Quality.MAX_720 to stringResource(R.string.quality_max_720),
                        SettingsRepository.Quality.MAX_480 to stringResource(R.string.quality_max_480),
                    ),
                    selected = quality,
                    onSelect = {
                        quality = it
                        settings.defaultQuality = it
                    },
                )
                Spacer(Modifier.height(8.dp))
                Spacer(Modifier.height(4.dp))
                SwitchRow(
                    label = stringResource(R.string.settings_auto_metadata),
                    checked = autoMeta,
                    onCheckedChange = {
                        autoMeta = it
                        settings.autoMetadata = it
                    },
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    stringResource(R.string.settings_storage_folder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(stringResource(R.string.storage_title)) {
                storage?.let { usage ->
                    listOf(R.string.storage_runtime to usage.runtime, R.string.storage_transfers to usage.transfers,
                        R.string.storage_cache to usage.cache, R.string.storage_records to usage.records).forEach { (label, bytes) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(label), style = MaterialTheme.typography.bodySmall)
                            Text(android.text.format.Formatter.formatShortFileSize(context, bytes), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                var storageDetails by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                TextButton({ storageDetails = !storageDetails }, Modifier.align(Alignment.End)) {
                    Text(if (storageDetails) "⌃" else "⌄", style = MaterialTheme.typography.titleMedium)
                }
                androidx.compose.animation.AnimatedVisibility(storageDetails) {
                    Text(stringResource(R.string.storage_explanation), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(enabled = !storageBusy, onClick = {
                    storageBusy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                context.imageLoader.diskCache?.clear()
                                com.aumakua.app.work.StorageMaintenance.sweep(container, manual = true)
                            }
                            storage = withContext(Dispatchers.IO) { com.aumakua.app.work.StorageMaintenance.usage(context) }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { snackbar.showSnackbar(context.getString(R.string.error_generic)) }
                        finally { storageBusy = false }
                    }
                }) { Text(stringResource(R.string.storage_clean)) }
            }

            PersonalizationBackupCard(container) {
                theme = settings.themeMode; language = settings.language; calendar = settings.calendarType
                quality = settings.defaultQuality; autoMeta = settings.autoMetadata
                notifyPost = settings.notifyNewPost; notifyStory = settings.notifyNewStory
                onThemeChanged(settings.themeMode)
                (context as? android.app.Activity)?.recreate()
            }

            // ---------- Notifications ----------
            SectionCard(stringResource(R.string.settings_section_notifications)) {
                SwitchRow(
                    label = stringResource(R.string.settings_notify_post),
                    checked = notifyPost,
                    onCheckedChange = {
                        notifyPost = it
                        settings.notifyNewPost = it
                    },
                )
                SwitchRow(
                    label = stringResource(R.string.settings_notify_story),
                    checked = notifyStory,
                    onCheckedChange = {
                        notifyStory = it
                        settings.notifyNewStory = it
                    },
                )
            }

            // ---------- Account ----------
            SectionCard(stringResource(R.string.settings_section_account)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.account_public_access_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.account_public_access_summary), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = accountMode, onCheckedChange = { enabled ->
                        if (!enabled) { settings.publicAccountUserId = null; accountMode = false }
                        else if (loggedInUsername == null) onOpenLogin() else confirmAccountMode = true
                    }, modifier = Modifier.testTag("public-account-access"))
                }
                Text(
                    loggedInUsername?.let {
                        stringResource(R.string.login_session_active, it)
                    } ?: stringResource(R.string.login_session_none),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenLogin) {
                        Text(
                            if (loggedInUsername == null) {
                                stringResource(R.string.login_button)
                            } else {
                                stringResource(R.string.login_title)
                            },
                        )
                    }
                    if (loggedInUsername != null) {
                        TextButton(onClick = { confirmLogout = true }) {
                            Text(stringResource(R.string.login_logout))
                        }
                    }
                }
            }

            // ---------- About and privacy ----------
            SectionCard(stringResource(R.string.settings_about), Modifier.testTag("settings-about-card")) {
                com.aumakua.app.ui.components.LegalNotices { open ->
                    TextButton(onClick = open, modifier = Modifier.fillMaxWidth().testTag("settings-about-identity")) {
                        Text(
                            stringResource(R.string.settings_about_identity),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Text(
                    stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().testTag("settings-version"),
                )

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Column(Modifier.fillMaxWidth().testTag("settings-privacy-container"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.settings_privacy), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.settings_privacy_text), style = MaterialTheme.typography.bodySmall)
                    HiddenProfilesContent(container)
                    TextButton(onClick = { confirmClearArchive = true }, modifier = Modifier.testTag("settings-clear-archive")) {
                        Text(stringResource(R.string.settings_clear_archive), color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // ---------- Updates ----------
            SectionCard(stringResource(R.string.settings_update), Modifier.testTag("settings-updates-card")) {
                when (val s = updateState) {
                    is SettingsViewModel.UpdateState.Idle -> Text(
                        stringResource(R.string.settings_update_idle), style = MaterialTheme.typography.bodyMedium)
                    is SettingsViewModel.UpdateState.NoUpdate -> Text(
                        stringResource(R.string.settings_update_none), style = MaterialTheme.typography.bodyMedium)
                    is SettingsViewModel.UpdateState.Checking -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.loading))
                    }
                    is SettingsViewModel.UpdateState.Available -> {
                        Text(
                            stringResource(R.string.settings_update_available, s.release.version),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (s.release.notes.isNotBlank()) {
                            Text(
                                stringResource(R.string.update_release_notes),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                s.release.notes.take(600),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.downloadUpdate(s.release) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.Default.SystemUpdate,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_download_update))
                        }
                    }
                    is SettingsViewModel.UpdateState.Downloading -> {
                        LinearProgressIndicator(
                            progress = { s.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            stringResource(R.string.settings_update_downloading, s.percent),
                        )
                    }
                    is SettingsViewModel.UpdateState.Ready -> {
                        Text(stringResource(R.string.settings_update_ready))
                        Button(
                            onClick = { vm.install(context, s.apkPath) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_install_update))
                        }
                    }
                    is SettingsViewModel.UpdateState.Error -> {
                        Text(
                            stringResource(
                                when (s.messageKey) {
                                    "checksum_mismatch" -> R.string.update_checksum_mismatch
                                    "signer_mismatch" -> R.string.update_signer_mismatch
                                    "install_blocked" -> R.string.update_install_blocked
                                    "err_not_found" -> R.string.err_not_found
                                    else -> R.string.error_network
                                },
                            ),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.checkUpdate() }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_check_update))
                    }
                    TextButton(onClick = { com.aumakua.app.ui.components.ExternalLinks.open(context,
                        "https://github.com/PaRHaM-M0/Aumakua") }, modifier = Modifier.weight(1f)) {
                        Text("GitHub")
                    }
                }
            }


            Spacer(Modifier.height(32.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SettingChoice(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        FlowRow(Modifier.fillMaxWidth().testTag("setting-choices-$label"),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { (value, text) ->
                FilterChip(
                    modifier = Modifier.testTag("choice-$value"),
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text(text, maxLines = 2) },
                )
            }
        }
    }
}

@Composable
private fun <T> SettingDropdown(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selected }?.second.orEmpty()
    Row(
        Modifier.fillMaxWidth().testTag("settings-quality-row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.weight(1.2f)) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth().testTag("settings-quality-dropdown"),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(selectedLabel, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded, { expanded = false }) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = { Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        onClick = { onSelect(value); expanded = false },
                        modifier = Modifier.testTag("choice-$value"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
