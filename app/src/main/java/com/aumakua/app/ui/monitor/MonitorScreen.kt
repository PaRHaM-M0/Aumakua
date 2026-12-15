package com.aumakua.app.ui.monitor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import coil.compose.AsyncImage
import com.aumakua.app.engine.SessionApi
import com.aumakua.app.engine.LinkParser
import com.aumakua.app.engine.WatchOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.core.DateTimeFormat
import com.aumakua.app.data.db.MonitoredPageEntity
import com.aumakua.app.data.db.ScheduleEntity
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.components.EmptyState
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.ui.nav.MonitorPrefilledHolder
import com.aumakua.app.work.MonitorWorker
import com.aumakua.app.work.NotificationHelper
import com.aumakua.app.work.SchedulePlanner
import com.aumakua.app.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MonitorViewModel(private val container: AppContainer) : ViewModel() {

    val pages: StateFlow<List<MonitoredPageEntity>> =
        container.monitorRepo.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val schedules: StateFlow<List<ScheduleEntity>> =
        container.schedulesRepo.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val loggedIn = MutableStateFlow(container.session.isLoggedIn())

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    val searchResult = MutableStateFlow<SessionApi.Profile?>(null)
    val searching = MutableStateFlow(false)
    fun search(input: String) {
        val username = LinkParser.profileUsername(input)
        if (username == null) { _error.value = "err_invalid_link"; return }
        searchResult.value = null
        searching.value = true
        viewModelScope.launch {
            try { searchResult.value = withContext(Dispatchers.IO) { container.sessionApi.profileByUsername(username) } }
            catch (e: Exception) { _error.value = AppError.fromThrowable(e).messageKey }
            finally { searching.value = false }
        }
    }

    val saving = MutableStateFlow(false)
    fun addPage(profile: SessionApi.Profile, selection: Set<String>, onDone: (Long) -> Unit) {
        if (saving.value) return
        saving.value = true
        viewModelScope.launch {
            try {
                val clean = profile.username
                if (clean.isEmpty()) return@launch
                val existing = container.monitorRepo.getByUsername(clean.lowercase())
                if (existing != null) {
                    container.monitorRepo.update(existing.copy(watchOptions = selection.joinToString(","),
                        profileSnapshot = null, highlightSnapshot = null, lastCheckedAt = null))
                    checkPage(existing.id)
                    onDone(existing.id)
                    return@launch
                }
                val id = container.monitorRepo.insert(
                    MonitoredPageEntity(
                        username = profile.username.lowercase(),
                        displayName = profile.fullName ?: profile.username,
                        profileUrl = "https://www.instagram.com/${profile.username}/",
                        avatarUrl = profile.avatarUrl,
                        active = true,
                        behavior = MonitorWorker.BEHAVIOR_NOTIFY,
                        baselineMediaId = null,
                        baselineStoryIds = "[]",
                        baselineHighlightIds = "[]",
                        lastCheckedAt = null,
                        lastNewCount = 0,
                        lastErrorKey = null,
                        addedAt = System.currentTimeMillis(),
                        instagramId = profile.id,
                        watchOptions = selection.joinToString(","),
                    ),
                )
                // First check records the baseline (no notifications).
                checkPage(id)
                onDone(id)
            } catch (e: AppError) {
                _error.value = e.messageKey
            } catch (t: Throwable) {
                _error.value = AppError.fromThrowable(t).messageKey
            } finally { saving.value = false }
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun removePage(page: MonitoredPageEntity) {
        viewModelScope.launch { container.monitorRepo.delete(page) }
    }

    fun toggleActive(page: MonitoredPageEntity) {
        viewModelScope.launch { container.monitorRepo.update(page.copy(active = !page.active)) }
    }

    fun toggleBehavior(page: MonitoredPageEntity) {
        viewModelScope.launch {
            container.monitorRepo.update(
                page.copy(
                    behavior = if (page.behavior == MonitorWorker.BEHAVIOR_NOTIFY) {
                        MonitorWorker.BEHAVIOR_AUTODOWNLOAD
                    } else {
                        MonitorWorker.BEHAVIOR_NOTIFY
                    },
                ),
            )
        }
    }

    fun checkPage(pageId: Long) {
        val req = OneTimeWorkRequestBuilder<MonitorWorker>()
            .setInputData(
                androidx.work.Data.Builder()
                    .putLong(MonitorWorker.KEY_PAGE_ID, pageId)
                    .putString(MonitorWorker.KEY_TRIGGER, MonitorWorker.TRIGGER_MANUAL)
                    .build(),
            )
            .build()
        WorkManager.getInstance(container.appContext)
            .enqueueUniqueWork(
                MonitorWorker.uniqueName(pageId),
                ExistingWorkPolicy.REPLACE,
                req,
            )
    }

    fun deleteSchedule(schedule: ScheduleEntity) {
        viewModelScope.launch {
            Scheduler.cancel(container.appContext, schedule.id)
            container.schedulesRepo.delete(schedule)
        }
    }

    fun toggleSchedule(schedule: ScheduleEntity) {
        viewModelScope.launch {
            val updated = schedule.copy(enabled = !schedule.enabled)
            container.schedulesRepo.update(updated)
            if (updated.enabled) {
                Scheduler.schedule(container.appContext, updated)
            } else {
                Scheduler.cancel(container.appContext, updated.id)
            }
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                MonitorViewModel(container) as T
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    container: AppContainer,
    onOpenPage: (Long) -> Unit,
    onEditSchedule: (Long) -> Unit,
    onOpenLogin: () -> Unit,
    onPreview: (String) -> Unit = {},
) {
    val vm: MonitorViewModel = viewModel(factory = MonitorViewModel.factory(container))
    val pages by vm.pages.collectAsStateWithLifecycle()
    val schedules by vm.schedules.collectAsStateWithLifecycle()
    val errorKey by vm.error.collectAsStateWithLifecycle()
    val loggedIn by vm.loggedIn.collectAsStateWithLifecycle()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.loggedIn.value = container.session.isLoggedIn()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val searchedProfile by vm.searchResult.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    var configuring by remember { mutableStateOf(false) }
    var watchSelection by remember { mutableStateOf(WatchOptions.selected(WatchOptions.DEFAULT)) }
    val favorites by container.favorites.profiles.collectAsStateWithLifecycle()
    var chooseFavorite by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var addText by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<MonitoredPageEntity?>(null) }
    var pendingDeleteSchedule by remember { mutableStateOf<ScheduleEntity?>(null) }

    // Prefill from a pasted profile link.
    LaunchedEffect(Unit) {
        MonitorPrefilledHolder.username.collect { u ->
            if (u != null) {
                addText = u
                showAdd = true
                MonitorPrefilledHolder.username.value = null
            }
        }
    }

    LaunchedEffect(errorKey) {
        errorKey?.let {
            val msg = context.getString(
                when (it) {
                    "err_login_required" -> R.string.err_login_required
                    "err_not_found" -> R.string.err_not_found
                    "err_private" -> R.string.err_private
                    "err_rate_limited" -> R.string.err_rate_limited
                    "error_network" -> R.string.error_network
                    else -> R.string.error_generic
                },
            )
            snackbar.showSnackbar(msg)
            vm.clearError()
        }
    }

    if (chooseFavorite) {
        AlertDialog(onDismissRequest = { chooseFavorite = false }, title = { Text(stringResource(R.string.favorites_title)) },
            text = {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (favorites.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Text(stringResource(R.string.favorites_empty))
                    }
                    items(favorites.size, key = { favorites[it].username }) { index ->
                        val favorite = favorites[index]
                        Card(onClick = {
                            addText = favorite.username; configuring = false; chooseFavorite = false
                            vm.searchResult.value = null
                        }) {
                            Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                AsyncImage(favorite.avatar, null, Modifier.fillMaxWidth().aspectRatio(1f),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                Text("@${favorite.username}", maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { chooseFavorite = false }) { Text(stringResource(R.string.close)) } })
    }
    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(stringResource(R.string.monitor_add_page)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = addText,
                        onValueChange = { addText = it; vm.searchResult.value = null; configuring = false },
                        label = { Text(stringResource(R.string.monitor_username_hint)) },
                        trailingIcon = { IconButton(onClick = { chooseFavorite = true }, enabled = !searching && !saving,
                            modifier = Modifier.testTag("monitor-favorites-picker")) {
                            Icon(Icons.Default.Star, stringResource(R.string.favorites_title), tint = MaterialTheme.colorScheme.primary)
                        } },
                        singleLine = true,
                        enabled = !searching && !saving,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth().testTag("monitor-username-input"),
                    )
                    if (searching) CircularProgressIndicator(Modifier.padding(12.dp))
                    searchedProfile?.let { profile ->
                        AsyncImage(profile.avatarUrl, contentDescription = null, modifier = Modifier.size(72.dp))
                        Text(profile.fullName ?: profile.username, style = MaterialTheme.typography.titleLarge)
                        Text("@${profile.username}")
                        Text(profile.biography)
                        Text(profile.externalUrl, color = MaterialTheme.colorScheme.primary)
                        if (configuring) {
                            WatchOptions.keys.forEach { key ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(key in watchSelection, { checked ->
                                        watchSelection = if (checked) watchSelection + key else watchSelection - key
                                    })
                                    Text(stringResource(watchLabel(key)))
                                }
                            }
                            Text(stringResource(R.string.watch_notes_explanation), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (!loggedIn) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.monitor_requires_login),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { showAdd = false; onOpenLogin() }) { Text(stringResource(R.string.browser_login)) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val profile = searchedProfile
                        when {
                            profile == null -> vm.search(addText)
                            !configuring -> configuring = true
                            else -> vm.addPage(profile, watchSelection) { id ->
                                showAdd = false
                                configuring = false
                                vm.searchResult.value = null
                                addText = ""
                                onOpenPage(id)
                            }
                        }
                    },
                    enabled = !saving && !searching && addText.isNotBlank() && (!configuring || (loggedIn && watchSelection.isNotEmpty())),
                ) { Text(stringResource(when {
                    searchedProfile == null -> R.string.search
                    !configuring -> R.string.watch_start
                    else -> R.string.save
                })) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingDelete?.let { page ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.monitor_remove)) },
            text = { Text(stringResource(R.string.monitor_remove_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.removePage(page)
                    pendingDelete = null
                }) { Text(stringResource(R.string.yes)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    pendingDeleteSchedule?.let { sched ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSchedule = null },
            title = { Text(stringResource(R.string.schedule_delete)) },
            text = { Text(stringResource(R.string.schedule_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteSchedule(sched)
                    pendingDeleteSchedule = null
                }) { Text(stringResource(R.string.yes)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSchedule = null }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    val locale = context.resources.configuration.locales[0]
    val cal = container.settings.calendarType

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.monitor_title)) }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { vm.searchResult.value = null; configuring = false; showAdd = true }) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = stringResource(R.string.monitor_add_page),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { AnalyticsCard(onPreview) }
            item {
                OutlinedButton(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null)
                    Text(stringResource(R.string.monitor_add_page))
                }
            }
            if (pages.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Default.Visibility,
                        title = stringResource(R.string.monitor_empty),
                        subtitle = if (loggedIn) {
                            stringResource(R.string.monitor_add_page)
                        } else {
                            stringResource(R.string.monitor_requires_login)
                        },
                        modifier = Modifier.padding(top = 48.dp),
                    )
                }
            }
            items(pages, key = { it.id }) { page ->
                PageCard(
                    page = page,
                    container = container,
                    onOpen = { onOpenPage(page.id) },
                    onToggleActive = { vm.toggleActive(page) },
                    onToggleBehavior = { vm.toggleBehavior(page) },
                    onCheckNow = { vm.checkPage(page.id) },
                    onDelete = { pendingDelete = page },
                    onWatchOptions = {
                        addText = page.username
                        watchSelection = WatchOptions.selected(page.watchOptions)
                        configuring = true
                        showAdd = true
                        vm.search(page.username)
                    },
                )
            }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.schedules_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(onClick = { onEditSchedule(-1L) }) {
                        Icon(Icons.Default.Add, contentDescription = null, Modifier.width(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.schedule_add))
                    }
                }
            }
            if (schedules.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.schedule_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(schedules, key = { "s${it.id}" }) { sched ->
                ScheduleCard(
                    schedule = sched,
                    container = container,
                    locale = locale,
                    cal = cal,
                    onToggle = { vm.toggleSchedule(sched) },
                    onEdit = { onEditSchedule(sched.id) },
                    onDelete = { pendingDeleteSchedule = sched },
                )
            }
        }
    }
}

@Composable
private fun PageCard(
    page: MonitoredPageEntity,
    container: AppContainer,
    onOpen: () -> Unit,
    onToggleActive: () -> Unit,
    onToggleBehavior: () -> Unit,
    onCheckNow: () -> Unit,
    onDelete: () -> Unit,
    onWatchOptions: () -> Unit,
) {
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    val cal = container.settings.calendarType
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Person, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("@${page.username}", style = MaterialTheme.typography.titleSmall)
                    page.lastCheckedAt?.let {
                        Text(
                            stringResource(
                                R.string.monitor_last_checked,
                                DateTimeFormat.format(it, cal, locale),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    if (page.active) {
                        stringResource(R.string.monitor_active)
                    } else {
                        stringResource(R.string.monitor_inactive)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (page.active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                )
                Switch(checked = page.active, onCheckedChange = { onToggleActive() })
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onToggleBehavior) {
                    Text(
                        if (page.behavior == MonitorWorker.BEHAVIOR_AUTODOWNLOAD) {
                            stringResource(R.string.monitor_behavior_autodownload)
                        } else {
                            stringResource(R.string.monitor_behavior_notify)
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onCheckNow) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.monitor_check_now),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.monitor_remove),
                    )
                }
            }

            TextButton(onClick = onWatchOptions) { Text(stringResource(R.string.watch_options)) }
            Text(WatchOptions.selected(page.watchOptions).joinToString(" · ") { context.getString(watchLabel(it)) },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            page.lastErrorKey?.let { key ->
                Text(
                    stringResource(
                        R.string.monitor_last_error,
                        stringResource(
                            when (key) {
                                "err_login_required" -> R.string.err_login_required
                                "err_private" -> R.string.err_private
                                "err_rate_limited" -> R.string.err_rate_limited
                                "error_network" -> R.string.error_network
                                else -> R.string.error_generic
                            },
                        ),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ScheduleCard(
    schedule: ScheduleEntity,
    container: AppContainer,
    locale: java.util.Locale,
    cal: com.aumakua.app.core.SettingsRepository.CalendarType,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val next = SchedulePlanner.nextRun(
        schedule.hour, schedule.minute, schedule.daysMask,
        System.currentTimeMillis(),
    )
    val days = SchedulePlanner.daysFromMask(schedule.daysMask)
    val dayLabels = listOf(
        R.string.schedule_day_sun, R.string.schedule_day_mon, R.string.schedule_day_tue,
        R.string.schedule_day_wed, R.string.schedule_day_thu, R.string.schedule_day_fri,
        R.string.schedule_day_sat,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        schedule.name.ifBlank {
                            context.getString(R.string.schedules_title)
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "%02d:%02d".format(java.util.Locale.ROOT, schedule.hour, schedule.minute) +
                            " · " +
                            days.sorted().joinToString("، ") {
                                context.getString(dayLabels[it])
                            },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    next?.let {
                        Text(
                            stringResource(
                                R.string.schedule_next_run,
                                DateTimeFormat.format(it, cal, locale),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Switch(checked = schedule.enabled, onCheckedChange = { onToggle() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onEdit) {
                    Text(stringResource(R.string.schedule_edit))
                }
                TextButton(onClick = onDelete) {
                    Text(stringResource(R.string.schedule_delete))
                }
            }
        }
    }
}

private fun watchLabel(key: String): Int = when (key) {
    "avatar" -> R.string.watch_avatar
    "bio" -> R.string.watch_bio
    "link" -> R.string.watch_link
    "username" -> R.string.watch_username
    "privacy" -> R.string.watch_privacy
    "stories" -> R.string.watch_stories
    "posts" -> R.string.watch_posts
    "notes" -> R.string.watch_notes
    else -> R.string.watch_highlights
}
