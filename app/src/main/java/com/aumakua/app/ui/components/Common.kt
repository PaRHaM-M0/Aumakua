package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.core.SettingsRepository

/** Empty / status state used across screens. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.outline,
        )
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** Card-style section with a title. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow
                ?: MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), content = content)
        }
    }
}

/** Maps a typed error to its localized message. */
@Composable
fun errorMessage(error: AppError): String {
    val base = stringResource(
        when (error.messageKey) {
            "err_invalid_link" -> R.string.err_invalid_link
            "err_private" -> R.string.err_private
            "err_deleted" -> R.string.err_deleted
            "err_not_found" -> R.string.err_not_found
            "err_login_required" -> R.string.err_login_required
            "err_external_access_blocked" -> R.string.external_access_error
            "err_public_access_blocked" -> if ((error as? AppError.PublicAccessBlocked)?.stage == "highlight-owner-required-for-account")
                R.string.account_highlight_owner_required else R.string.err_public_access_blocked
            "err_rate_limited" -> R.string.err_rate_limited
            "err_expired_story" -> R.string.err_expired_story
            "login_challenge" -> R.string.login_challenge
            "error_network" -> R.string.error_network
            else -> R.string.err_unknown
        },
    )
    // Surface the internal stage next to the localized sentence so a report or
    // screenshot identifies the exact refusal instead of only the generic text.
    val stage = when (error) {
        is AppError.PublicAccessBlocked -> error.stage
        is AppError.ExternalAccessBlocked -> error.stage
        else -> null
    }
    return if (stage.isNullOrBlank()) base else "$base\n[$stage]"
}

/** Localized status label for download states. */
@Composable
fun statusLabel(state: String): String = stringResource(
    when (state) {
        "QUEUED" -> R.string.status_queued
        "RUNNING" -> R.string.status_running
        "PAUSED" -> R.string.status_paused
        "DONE" -> R.string.status_done
        "FAILED" -> R.string.status_failed
        "CANCELED" -> R.string.status_canceled
        else -> R.string.error_generic
    },
)

/** Localized quality label. */
@Composable
fun qualityLabel(q: SettingsRepository.Quality): String = stringResource(
    when (q) {
        SettingsRepository.Quality.HIGHEST -> R.string.quality_highest
        SettingsRepository.Quality.MAX_1080 -> R.string.quality_max_1080
        SettingsRepository.Quality.MAX_720 -> R.string.quality_max_720
        SettingsRepository.Quality.MAX_480 -> R.string.quality_max_480
    },
)
