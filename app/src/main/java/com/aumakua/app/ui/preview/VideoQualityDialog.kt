package com.aumakua.app.ui.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aumakua.app.R

internal data class QualityEntry(val key: String, val label: String, val edges: List<Int>)

/** Only resolutions returned for that exact video; images have no quality control. */
@Composable
internal fun VideoQualityDialog(entries: List<QualityEntry>, choices: Map<String, Int>,
    onChoice: (String, Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.video_quality)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                entries.forEach { entry ->
                    Text(entry.label, maxLines = 2)
                    var expanded by remember(entry.key) { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { expanded = true }) {
                            Text(choices[entry.key]?.takeIf { it > 0 }?.let { "$it p" } ?: stringResource(R.string.quality_highest))
                        }
                        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.quality_highest)) }, onClick = {
                                onChoice(entry.key, 0); expanded = false
                            })
                            entry.edges.distinct().sortedDescending().forEach { edge ->
                                DropdownMenuItem(text = { Text("$edge p") }, onClick = {
                                    onChoice(entry.key, edge); expanded = false
                                })
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.quality_done)) } })
}
