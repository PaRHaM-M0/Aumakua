package com.aumakua.app.ui.downloads

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.WorkManager
import com.aumakua.app.R
import com.aumakua.app.core.DateTimeFormat
import com.aumakua.app.data.db.DownloadTaskEntity
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.components.EmptyState
import com.aumakua.app.ui.components.statusLabel
import com.aumakua.app.work.DownloadLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DownloadsViewModel(private val container: AppContainer) : ViewModel() {

    val filter = MutableStateFlow("ALL")
    val newestFirst = MutableStateFlow(true)

    val allTasks: StateFlow<List<DownloadTaskEntity>> = container.downloadsRepo.observe("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasks: StateFlow<List<DownloadTaskEntity>> =
        combine(filter, newestFirst, allTasks) { f, newest, all ->
            val filtered = if (f == "ALL") all else all.filter { it.state == f }
            if (newest) filtered else filtered.sortedBy { it.createdAt }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setFilter(f: String) {
        filter.value = f
    }

    fun toggleSort() {
        newestFirst.value = !newestFirst.value
    }

    fun cancel(task: DownloadTaskEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            container.downloadsRepo.cancel(task.id)
            WorkManager.getInstance(container.appContext)
                .cancelUniqueWork(com.aumakua.app.work.DownloadWorker.uniqueName(task.id))
            com.aumakua.app.work.DownloadWorker.cleanCanceled(container, task.id)
        }
    }

    fun pause(task: DownloadTaskEntity) {
        viewModelScope.launch(Dispatchers.IO) { DownloadLauncher.pause(container, task.id) }
    }
    fun resume(task: DownloadTaskEntity) {
        viewModelScope.launch(Dispatchers.IO) { DownloadLauncher.resume(container, task.id) }
    }

    fun retry(task: DownloadTaskEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            DownloadLauncher.retry(container, task.id)
        }
    }

    fun clearFinished() {
        viewModelScope.launch(Dispatchers.IO) {
            container.downloadsRepo.clearFinished().forEach { com.aumakua.app.work.DownloadWorker.cleanRemoved(container, it) }
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DownloadsViewModel(container) as T
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(container: AppContainer) {
    val vm: DownloadsViewModel = viewModel(factory = DownloadsViewModel.factory(container))
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val allTasks by vm.allTasks.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val newestFirst by vm.newestFirst.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var confirmClear by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }

    val filters = listOf(
        "ALL" to stringResource(R.string.downloads_all),
        "QUEUED" to stringResource(R.string.status_queued),
        "RUNNING" to stringResource(R.string.status_running),
        "PAUSED" to stringResource(R.string.status_paused),
        "DONE" to stringResource(R.string.status_done),
        "FAILED" to stringResource(R.string.status_failed),
        "CANCELED" to stringResource(R.string.status_canceled),
    )
    val matching = tasks.filter { it.title.contains(search.trim(), ignoreCase = true) }
    val active = matching.filter { it.state in setOf("QUEUED", "RUNNING", "PAUSED") }
    val recent = matching.filter { it.state in setOf("DONE", "FAILED", "CANCELED") }
    val queuedCount = allTasks.count { it.state == "QUEUED" }
    val runningCount = allTasks.count { it.state == "RUNNING" }
    val pausedCount = allTasks.count { it.state == "PAUSED" }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.downloads_clear_history)) },
            text = { Text(stringResource(R.string.downloads_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = { vm.clearFinished(); confirmClear = false }) {
                    Text(stringResource(R.string.yes))
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.no)) } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.downloads_title)) },
                actions = {
                    IconButton(onClick = { vm.toggleSort() }, modifier = Modifier.testTag("downloads-sort")) {
                        Icon(Icons.Default.Sort,
                            contentDescription = if (newestFirst) stringResource(R.string.downloads_sort_newest)
                            else stringResource(R.string.downloads_sort_oldest))
                    }
                    IconButton(onClick = { confirmClear = true }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.downloads_clear_history))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.downloads_queue_summary), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact = maxWidth < 380.dp || LocalDensity.current.fontScale >= 1.3f
                        if (compact) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                DownloadStat(stringResource(R.string.status_running), runningCount.toString(), Modifier.fillMaxWidth().testTag("queue-stat-running"))
                                DownloadStat(stringResource(R.string.status_queued), queuedCount.toString(), Modifier.fillMaxWidth().testTag("queue-stat-queued"))
                                DownloadStat(stringResource(R.string.status_paused), pausedCount.toString(), Modifier.fillMaxWidth().testTag("queue-stat-paused"))
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DownloadStat(stringResource(R.string.status_running), runningCount.toString(), Modifier.weight(1f).testTag("queue-stat-running"))
                                DownloadStat(stringResource(R.string.status_queued), queuedCount.toString(), Modifier.weight(1f).testTag("queue-stat-queued"))
                                DownloadStat(stringResource(R.string.status_paused), pausedCount.toString(), Modifier.weight(1f).testTag("queue-stat-paused"))
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.downloads_search)) },
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEach { (key, label) ->
                    FilterChip(selected = filter == key, onClick = { vm.setFilter(key) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) })
                }
            }
            if (matching.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.Download,
                    title = stringResource(if (allTasks.isEmpty()) R.string.downloads_empty else R.string.downloads_no_results),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f).testTag("downloads-task-list"),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (active.isNotEmpty()) {
                        item(key = "active-header") { SectionHeading(stringResource(R.string.downloads_active_section), active.size) }
                        items(active, key = { it.id }) { task ->
                            DownloadTaskItem(task, container, vm, context, scope, snackbar)
                        }
                    }
                    if (recent.isNotEmpty()) {
                        item(key = "history-header") { SectionHeading(stringResource(R.string.downloads_recent_section), recent.size) }
                        items(recent, key = { it.id }) { task ->
                            DownloadTaskItem(task, container, vm, context, scope, snackbar)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DownloadTaskItem(
    task: DownloadTaskEntity,
    container: AppContainer,
    vm: DownloadsViewModel,
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    snackbar: SnackbarHostState,
) {
    TaskCard(
        task = task,
        container = container,
        onCancel = { vm.cancel(task) },
        onRetry = { vm.retry(task) },
        onPause = { vm.pause(task) },
        onResume = { vm.resume(task) },
        onOpen = { uri ->
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)).apply {
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }.onFailure { scope.launch { snackbar.showSnackbar(context.getString(R.string.error_generic)) } }
        },
    )
}

@Composable
internal fun TaskCard(
    task: DownloadTaskEntity,
    container: AppContainer,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val locale = LocalContext.current.resources.configuration.locales[0]
    val cal = container.settings.calendarType
    var expanded by remember(task.id) { mutableStateOf(true) }
    Card(Modifier.fillMaxWidth().testTag("download-task-${task.id}")) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 360.dp || LocalDensity.current.fontScale >= 1.3f
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TaskHeader(task, expanded, compact, locale, cal) { expanded = !expanded }

            if (expanded) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (task.state in setOf("RUNNING", "QUEUED", "PAUSED")) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${task.progress}%", style = MaterialTheme.typography.titleMedium)
                    Text("${task.doneItems} / ${task.totalItems}", style = MaterialTheme.typography.labelMedium)
                }
                LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            val context = LocalContext.current
            fun size(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
            if (task.state == "RUNNING") {
                val speed = if (task.bytesPerSecond > 0) stringResource(R.string.downloads_rate_value, size(task.bytesPerSecond)) else "—"
                val eta = if (task.etaSeconds >= 0) android.text.format.DateUtils.formatElapsedTime(task.etaSeconds) else "—"
                val etaLabel = stringResource(if (task.kind == "EXTERNAL") R.string.downloads_stat_stage_eta else R.string.downloads_stat_eta)
                if (compact) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DownloadStat(stringResource(R.string.downloads_stat_speed), speed, Modifier.fillMaxWidth())
                    DownloadStat(etaLabel, eta, Modifier.fillMaxWidth())
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DownloadStat(stringResource(R.string.downloads_stat_speed), speed, Modifier.weight(1f))
                    DownloadStat(etaLabel, eta, Modifier.weight(1f))
                }
            }
            if (task.state == "DONE") {
                val duration = if (task.activeMillis > 0) android.text.format.DateUtils.formatElapsedTime((task.activeMillis / 1000).coerceAtLeast(1)) else "—"
                val average = if (task.averageBytesPerSecond > 0) stringResource(R.string.downloads_rate_value, size(task.averageBytesPerSecond)) else "—"
                if (compact) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DownloadStat(stringResource(R.string.downloads_stat_duration), duration,
                        Modifier.fillMaxWidth().testTag("download-duration-${task.id}"))
                    DownloadStat(stringResource(R.string.downloads_stat_average), average,
                        Modifier.fillMaxWidth().testTag("download-average-${task.id}"))
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DownloadStat(stringResource(R.string.downloads_stat_duration), duration,
                        Modifier.weight(1f).testTag("download-duration-${task.id}"))
                    DownloadStat(stringResource(R.string.downloads_stat_average), average,
                        Modifier.weight(1f).testTag("download-average-${task.id}"))
                }
            }
            if (task.transferredBytes > 0 || task.state in setOf("RUNNING", "PAUSED")) Text(
                size(task.transferredBytes) + if (task.transferTotalBytes >= task.transferredBytes && task.transferTotalBytes > 0)
                    " / ${size(task.transferTotalBytes)}" else if (task.state in setOf("RUNNING", "PAUSED")) " / —" else "",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (task.state == "FAILED") {
                val key = task.errorKey ?: "error_generic"
                val msgRes = when (key) {
                    "quality_fallback" -> R.string.quality_fallback
                    "err_external_access_blocked" -> R.string.external_access_error
                    "err_private" -> R.string.err_private
                    "err_deleted" -> R.string.err_deleted
                    "err_not_found" -> R.string.err_not_found
                    "err_login_required" -> R.string.err_login_required
                    "err_rate_limited" -> R.string.err_rate_limited
                    "error_network" -> R.string.error_network
                    "err_invalid_link" -> R.string.err_invalid_link
                    else -> R.string.error_generic
                }
                Text(
                    stringResource(R.string.downloads_failed_reason, stringResource(msgRes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            TaskActions(task, compact, onPause, onResume, onCancel, onRetry, onOpen)
            }
        }
    }
}
}

@Composable
private fun TaskHeader(
    task: DownloadTaskEntity,
    expanded: Boolean,
    compact: Boolean,
    locale: java.util.Locale,
    calendar: com.aumakua.app.core.SettingsRepository.CalendarType,
    onToggle: () -> Unit,
) {
    val titleAndDate: @Composable ColumnScope.() -> Unit = {
        Text(task.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(DateTimeFormat.format(task.createdAt, calendar, locale),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val badgeColor = when (task.state) {
        "FAILED" -> MaterialTheme.colorScheme.errorContainer
        "CANCELED" -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    if (compact) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onToggle).testTag("download-task-header-${task.id}"),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), content = titleAndDate)
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(Modifier.align(Alignment.Start), shape = RoundedCornerShape(12.dp), color = badgeColor) {
                Text(statusLabel(task.state), Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    } else {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).testTag("download-task-header-${task.id}"),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), content = titleAndDate)
            Surface(shape = RoundedCornerShape(12.dp), color = badgeColor) {
                Text(statusLabel(task.state), Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall)
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TaskActions(
    task: DownloadTaskEntity,
    compact: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val buttonModifier = if (compact) Modifier.fillMaxWidth() else Modifier
    val groupModifier = if (compact) Modifier.fillMaxWidth() else Modifier
    if (compact) Column(groupModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        when (task.state) {
            "QUEUED", "RUNNING" -> {
                TextButton(onClick = onPause, modifier = buttonModifier.testTag("download-action-pause-${task.id}")) { Text(stringResource(R.string.downloads_pause)) }
                TextButton(onClick = onCancel, modifier = buttonModifier.testTag("download-action-cancel-${task.id}")) { Text(stringResource(R.string.downloads_cancel)) }
            }
            "PAUSED" -> {
                TextButton(onClick = onResume, modifier = buttonModifier) { Text(stringResource(R.string.downloads_resume)) }
                TextButton(onClick = onCancel, modifier = buttonModifier) { Text(stringResource(R.string.downloads_cancel)) }
            }
            "FAILED", "CANCELED" -> TextButton(onClick = onRetry, modifier = buttonModifier) {
                Icon(Icons.Default.Refresh, contentDescription = null, Modifier.width(18.dp))
                Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.retry))
            }
            "DONE" -> task.outputPath?.let { uri -> TextButton(onClick = { onOpen(uri) }, modifier = buttonModifier) {
                Icon(Icons.Default.OpenInNew, contentDescription = null, Modifier.width(18.dp))
                Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.downloads_open_folder))
            } }
        }
    } else Row(groupModifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        when (task.state) {
            "QUEUED", "RUNNING" -> {
                TextButton(onClick = onPause, modifier = Modifier.testTag("download-action-pause-${task.id}")) { Text(stringResource(R.string.downloads_pause)) }
                TextButton(onClick = onCancel, modifier = Modifier.testTag("download-action-cancel-${task.id}")) { Text(stringResource(R.string.downloads_cancel)) }
            }
            "PAUSED" -> {
                TextButton(onClick = onResume) { Text(stringResource(R.string.downloads_resume)) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.downloads_cancel)) }
            }
            "FAILED", "CANCELED" -> TextButton(onClick = onRetry) {
                Icon(Icons.Default.Refresh, contentDescription = null, Modifier.width(18.dp))
                Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.retry))
            }
            "DONE" -> task.outputPath?.let { uri -> TextButton(onClick = { onOpen(uri) }) {
                Icon(Icons.Default.OpenInNew, contentDescription = null, Modifier.width(18.dp))
                Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.downloads_open_folder))
            } }
        }
    }
}

@Composable
private fun DownloadStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.titleSmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
