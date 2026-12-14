package com.aumakua.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aumakua.app.R

internal class PageReloadState {
    var owner by mutableStateOf<Any?>(null)
    var busy by mutableStateOf(false)
    var reload: (() -> Unit)? = null
}
private val LocalPageReload = staticCompositionLocalOf<PageReloadState?> { null }

/** Register the actual loader, not a cosmetic redraw or a second concurrent request. */
@Composable
fun PageReloadEffect(busy: Boolean, onReload: () -> Unit) {
    val host = LocalPageReload.current ?: return
    val owner = remember { Any() }
    val current by rememberUpdatedState(onReload)
    DisposableEffect(host, owner) {
        host.owner = owner
        host.reload = { current() }
        onDispose { if (host.owner === owner) { host.owner = null; host.reload = null; host.busy = false } }
    }
    SideEffect { if (host.owner === owner) host.busy = busy }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageReloadHost(route: Any?, content: @Composable () -> Unit) {
    // Reset both the loader registration AND Material's nested-scroll offset on navigation.
    key(route) {
        val state = remember { PageReloadState() }
        CompositionLocalProvider(LocalPageReload provides state) {
            var pullRequested by remember { mutableStateOf(false) }
            LaunchedEffect(pullRequested, state.busy) {
                if (pullRequested && !state.busy) {
                    // Acknowledge even a synchronous/cached/no-op refresh for one rendered
                    // cycle. Material needs a true -> false transition to retract its offset.
                    kotlinx.coroutines.delay(250)
                    if (!state.busy) pullRequested = false
                }
            }
            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(isRefreshing = pullRequested, state = pullState,
                indicator = {
                    if (pullRequested || pullState.distanceFraction > 0f) {
                        PullToRefreshDefaults.Indicator(state = pullState, isRefreshing = pullRequested,
                            modifier = Modifier.align(Alignment.TopCenter).testTag("page-pull-indicator"))
                    }
                },
                onRefresh = {
                    if (!pullRequested) {
                        pullRequested = true
                        if (!state.busy) state.reload?.invoke()
                    }
                },
                modifier = Modifier.fillMaxSize()) {
                content()
            }
        }
    }
}

@Composable
fun ReloadButton(busy: Boolean = false, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val angle = if (busy) {
        val transition = rememberInfiniteTransition(label = "reload")
        val value by transition.animateFloat(0f, 360f,
            infiniteRepeatable(tween(900, easing = LinearEasing)), label = "reload-angle")
        value
    } else 0f
    Surface(modifier.size(40.dp), shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .94f), tonalElevation = 2.dp) {
        IconButton(onClick, enabled = !busy, modifier = Modifier.fillMaxSize().testTag("page-reload")) {
            Icon(Icons.Default.Refresh, stringResource(R.string.retry), Modifier.size(21.dp).rotate(angle))
        }
    }
}
