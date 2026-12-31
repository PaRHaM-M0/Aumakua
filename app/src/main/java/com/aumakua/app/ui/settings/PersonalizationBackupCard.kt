package com.aumakua.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aumakua.app.BuildConfig
import com.aumakua.app.R
import com.aumakua.app.data.PersonalizationBackup
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PersonalizationBackupCard(container: AppContainer, onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var pending by remember { mutableStateOf<PersonalizationBackup.Prepared?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val bytes = PersonalizationBackup.export(container.settings, container.favorites).toByteArray(Charsets.UTF_8)
                    require(bytes.size <= PersonalizationBackup.MAX_BYTES)
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                }
                message = R.string.backup_done
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = R.string.backup_failed }
            finally { busy = false }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                pending = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytesLimited() }
                    PersonalizationBackup.prepare(bytes.toString(Charsets.UTF_8))
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = R.string.backup_failed }
            finally { busy = false }
        }
    }
    SectionCard(stringResource(R.string.backup_title)) {
        Text(stringResource(R.string.backup_summary), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({ export.launch("Aumakua-${BuildConfig.VERSION_NAME}-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS", java.util.Locale.ROOT).format(java.util.Date())}-preferences.json") }, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.backup_export)) }
            OutlinedButton({ import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.backup_import)) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
    }
    var merge by remember { mutableStateOf(true) }
    pending?.let { prepared ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(stringResource(R.string.backup_import)) },
            text = { Column {
                Text(stringResource(R.string.backup_replace, prepared.favorites.profiles.size, prepared.favorites.categories.size))
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(merge, { merge = true }); TextButton({ merge = true }) { Text(stringResource(R.string.backup_merge)) }
                    RadioButton(!merge, { merge = false }); TextButton({ merge = false }) { Text(stringResource(R.string.backup_replace_option)) }
                }
                Text(stringResource(R.string.backup_merge_note), style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) { PersonalizationBackup.restore(prepared, container.settings, container.favorites, merge) }
                        pending = null; message = R.string.backup_done; onRestored()
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { message = R.string.backup_failed }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.backup_import)) } },
            dismissButton = { TextButton({ pending = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
    }
}

private fun java.io.InputStream.readBytesLimited(): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= PersonalizationBackup.MAX_BYTES)
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
