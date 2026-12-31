package com.aumakua.app.ui.login

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.aumakua.app.R

/** Offered only after verified login. Login alone never grants public-account access. */
@Composable
internal fun LoginAccessChoice(onUseAccount: () -> Unit, onKeepGuest: () -> Unit) {
    AlertDialog(onDismissRequest = onKeepGuest,
        title = { Text(stringResource(R.string.login_access_title)) },
        text = { Text(stringResource(R.string.login_access_summary)) },
        confirmButton = {
            TextButton(onClick = onUseAccount, modifier = Modifier.testTag("login-use-account")) {
                Text(stringResource(R.string.login_access_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepGuest, modifier = Modifier.testTag("login-keep-guest")) {
                Text(stringResource(R.string.login_access_guest))
            }
        })
}
