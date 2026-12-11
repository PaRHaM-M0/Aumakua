package com.aumakua.app.ui.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aumakua.app.R
import com.aumakua.app.data.db.MonitoredPageEntity
import com.aumakua.app.data.db.ScheduleEntity
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.components.SectionCard
import com.aumakua.app.work.MonitorWorker
import com.aumakua.app.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScheduleEditViewModel(
    private val container: AppContainer,
    private val scheduleId: Long,
) : androidx.lifecycle.ViewModel() {

    val existing = MutableStateFlow<ScheduleEntity?>(null)
    val pages: StateFlow<List<MonitoredPageEntity>> =
        container.monitorRepo.observeAll()
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                emptyList(),
            )

    val saved = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    init {
        if (scheduleId > 0) {
            viewModelScope.launch {
                existing.value = withContext(Dispatchers.IO) {
                    container.schedulesRepo.getById(scheduleId)
                }
            }
        }
    }

    fun save(schedule: ScheduleEntity) {
        viewModelScope.launch {
            try {
                val id = if (schedule.id > 0) {
                    container.schedulesRepo.update(schedule)
                    schedule.id
                } else {
                    container.schedulesRepo.insert(schedule.copy(id = 0))
                }
                val savedEntity = container.schedulesRepo.getById(id) ?: schedule.copy(id = id)
                if (savedEntity.enabled) {
                    Scheduler.schedule(container.appContext, savedEntity)
                }
                saved.value = true
            } catch (t: Throwable) {
                error.value = t.message
            }
        }
    }

    fun delete(schedule: ScheduleEntity) {
        viewModelScope.launch {
            Scheduler.cancel(container.appContext, schedule.id)
            container.schedulesRepo.delete(schedule)
            saved.value = true
        }
    }

    companion object {
        fun factory(container: AppContainer, scheduleId: Long) =
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                    ScheduleEditViewModel(container, scheduleId) as T
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleEditScreen(
    container: AppContainer,
    scheduleId: Long,
    onDone: () -> Unit,
) {
    val vm: ScheduleEditViewModel = viewModel(
        factory = ScheduleEditViewModel.factory(container, scheduleId),
    )
    val existing by vm.existing.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()

    var name by remember { mutableStateOf("") }
    var hour by remember { mutableStateOf(9) }
    var minute by remember { mutableStateOf(0) }
    var days by remember { mutableStateOf((0..6).toSet()) }
    var behavior by remember { mutableStateOf(MonitorWorker.BEHAVIOR_NOTIFY) }
    var targetPageId by remember { mutableStateOf<Long?>(null) }
    var enabled by remember { mutableStateOf(true) }
    var loaded by remember { mutableStateOf(scheduleId <= 0) }
    var showTimePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(existing) {
        existing?.let { s ->
            name = s.name
            hour = s.hour
            minute = s.minute
            days = com.aumakua.app.work.SchedulePlanner.daysFromMask(s.daysMask)
            behavior = s.behavior
            targetPageId = s.targetPageId
            enabled = s.enabled
            loaded = true
        }
    }
    LaunchedEffect(saved) {
        if (saved) onDone()
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.schedule_delete)) },
            text = { Text(stringResource(R.string.schedule_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    existing?.let { vm.delete(it) }
                    confirmDelete = false
                }) { Text(stringResource(R.string.yes)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (scheduleId > 0) R.string.schedule_edit else R.string.schedule_add,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.close),
                        )
                    }
                },
                actions = {
                    if (existing != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.schedule_delete),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (!loaded) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.loading))
            }
            return@Scaffold
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (pages.isEmpty()) {
                Text(
                    stringResource(R.string.schedule_no_pages),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            SectionCard(stringResource(R.string.schedule_name_hint)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.schedule_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionCard(stringResource(R.string.schedule_time)) {
                OutlinedButton(onClick = { showTimePicker = true }) {
                    Text(
                        "%02d:%02d".format(java.util.Locale.ROOT, hour, minute),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }

            SectionCard(stringResource(R.string.schedule_days)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val dayLabels = listOf(
                        R.string.schedule_day_sun, R.string.schedule_day_mon,
                        R.string.schedule_day_tue, R.string.schedule_day_wed,
                        R.string.schedule_day_thu, R.string.schedule_day_fri,
                        R.string.schedule_day_sat,
                    )
                    dayLabels.forEachIndexed { idx, res ->
                        FilterChip(
                            selected = idx in days,
                            onClick = {
                                days = if (idx in days) days - idx else days + idx
                            },
                            label = { Text(stringResource(res)) },
                        )
                    }
                }
                if (days.isEmpty()) {
                    Text(
                        stringResource(R.string.schedule_pick_day),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            SectionCard(stringResource(R.string.schedule_behavior)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = behavior == MonitorWorker.BEHAVIOR_NOTIFY,
                        onClick = { behavior = MonitorWorker.BEHAVIOR_NOTIFY },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) { Text(stringResource(R.string.monitor_behavior_notify)) }
                    SegmentedButton(
                        selected = behavior == MonitorWorker.BEHAVIOR_AUTODOWNLOAD,
                        onClick = { behavior = MonitorWorker.BEHAVIOR_AUTODOWNLOAD },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) { Text(stringResource(R.string.monitor_behavior_autodownload)) }
                }
            }

            SectionCard(stringResource(R.string.schedule_target)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = targetPageId == null,
                        onClick = { targetPageId = null },
                        label = { Text(stringResource(R.string.schedule_target_all)) },
                    )
                    pages.forEach { p ->
                        FilterChip(
                            selected = targetPageId == p.id,
                            onClick = {
                                targetPageId = if (targetPageId == p.id) null else p.id
                            },
                            label = { Text("@${p.username}") },
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.schedule_enabled))
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            Button(
                onClick = {
                    if (days.isEmpty()) return@Button
                    val base = existing.value
                    val entity = ScheduleEntity(
                        id = base?.id ?: 0,
                        name = name,
                        hour = hour,
                        minute = minute,
                        daysMask = com.aumakua.app.work.SchedulePlanner.maskForDays(days),
                        behavior = behavior,
                        targetPageId = targetPageId,
                        enabled = enabled,
                        lastRunAt = base?.lastRunAt,
                        createdAt = base?.createdAt ?: System.currentTimeMillis(),
                    )
                    vm.save(entity)
                },
                enabled = days.isNotEmpty() && (pages.isNotEmpty() || targetPageId == null),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.save))
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // Time picker dialog
    if (showTimePicker) {
        TimePickerDialog(
            initialHour = hour,
            initialMinute = minute,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                hour = h
                minute = m
                showTimePicker = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val state = rememberTimePickerState(initialHour = initialHour, initialMinute = initialMinute)
    Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TimePicker(state = state)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(
                        onClick = { onConfirm(state.hour, state.minute) },
                    ) { Text(stringResource(R.string.ok)) }
                }
            }
        }
    }
}
