package com.aumakua.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.LinkParser

/** Privacy subsection content; the parent About card owns the shared visual container. */
@Composable
internal fun HiddenProfilesContent(container: AppContainer) {
    var hidden by remember { mutableStateOf(container.settings.hiddenProfiles) }
    var open by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    fun save(next: Set<String>) { container.settings.hiddenProfiles = next; hidden = container.settings.hiddenProfiles }
    TextButton({ open = true }, modifier = Modifier.testTag("settings-hidden-profiles")) {
        Text("${stringResource(R.string.hidden_profiles)} (${hidden.size})")
    }
    if (open) AlertDialog(onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.hidden_profiles)) },
        modifier = Modifier.testTag("hidden-profiles-dialog"),
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(input, { input = it }, singleLine = true,
                label = { Text(stringResource(R.string.hidden_add)) }, modifier = Modifier.testTag("hidden-profile-input"))
            val username = LinkParser.profileUsername(input)?.lowercase(java.util.Locale.ROOT)
            TextButton(enabled = username != null, onClick = { username?.let { save(hidden + it); input = "" } }) {
                Text(stringResource(R.string.hidden_add))
            }
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(hidden.sorted(), key = { it }) { name ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(name, Modifier.weight(1f).padding(vertical = 12.dp))
                        TextButton({ save(hidden - name) }) { Text("×") }
                    }
                }
            }
        } }, confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } })
}
