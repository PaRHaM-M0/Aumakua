package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.aumakua.app.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadModeControl(zip: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().testTag("download-mode")) {
        SegmentedButton(selected = !zip, onClick = { onChange(false) }, enabled = enabled,
            shape = SegmentedButtonDefaults.itemShape(0, 2), modifier = Modifier.testTag("download-mode-files")) {
            Text(stringResource(R.string.preview_mode_files))
        }
        SegmentedButton(selected = zip, onClick = { onChange(true) }, enabled = enabled,
            shape = SegmentedButtonDefaults.itemShape(1, 2), modifier = Modifier.testTag("download-mode-zip")) {
            Text(stringResource(R.string.preview_mode_zip))
        }
    }
}
