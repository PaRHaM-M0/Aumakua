package com.aumakua.app.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.aumakua.app.ui.theme.LocalLiquidGlass
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.aumakua.app.ui.theme.GlassBackdrop
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aumakua.app.R
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.archive.ArchiveScreen
import com.aumakua.app.ui.browser.BrowserScreen
import com.aumakua.app.ui.downloads.DownloadsScreen
import com.aumakua.app.ui.home.HomeScreen
import com.aumakua.app.ui.login.LoginScreen
import com.aumakua.app.ui.monitor.MonitorDetailScreen
import com.aumakua.app.ui.monitor.MonitorScreen
import com.aumakua.app.ui.monitor.ScheduleEditScreen
import com.aumakua.app.ui.preview.PreviewScreen
import com.aumakua.app.ui.settings.SettingsScreen

internal data class Tab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

internal val tabs = listOf(
    Tab("home", R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    Tab("downloads", R.string.nav_downloads, Icons.Filled.Download, Icons.Outlined.Download),
    Tab("monitor", R.string.nav_monitor, Icons.Filled.Visibility, Icons.Outlined.Visibility),
    Tab("archive", R.string.nav_archive, Icons.Filled.Archive, Icons.Outlined.Archive),
    Tab("settings", R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
)

object Routes {
    const val HOME = "home"
    const val DOWNLOADS = "downloads"
    const val MONITOR = "monitor"
    const val ARCHIVE = "archive"
    const val SETTINGS = "settings"
    const val LOGIN = "login"
    const val PREVIEW = "preview/{url}"
    const val MONITOR_DETAIL = "monitor/{pageId}"
    const val SCHEDULE_EDIT = "schedule/{scheduleId}"

    fun preview(url: String): String =
        "preview/" + android.net.Uri.encode(url)

    fun monitorDetail(pageId: Long): String = "monitor/$pageId"

    fun scheduleEdit(scheduleId: Long): String = "schedule/$scheduleId"
}

@Composable
fun AumakuaAppUi(
    container: AppContainer,
    startRoute: String,
    onThemeChanged: (SettingsRepository.ThemeMode) -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    LaunchedEffect(navController) {
        com.aumakua.app.SharedLinkHolder.link.collect { url ->
            if (url != null) {
                com.aumakua.app.SharedLinkHolder.link.value = null
                val profile = com.aumakua.app.engine.LinkParser.profileUsername(url)
                navController.navigate(if (profile != null) "profile/$profile" else Routes.preview(url)) {
                    launchSingleTop = true
                }
            }
        }
    }

    fun search(input: String) {
        val profile = com.aumakua.app.engine.LinkParser.profileUsername(input.trim())
        val destination = if (profile != null) "profile/$profile" else Routes.preview(input.trim())
        navController.navigate(destination) { launchSingleTop = true }
    }

    fun selectRoot(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { inclusive = route == Routes.HOME }
            launchSingleTop = true
            // Never restore a nested preview/download stack as the Home destination.
            restoreState = false
        }
    }

    LaunchedEffect(startRoute) {
        if (startRoute != Routes.HOME && tabs.any { it.route == startRoute }) selectRoot(startRoute)
    }

    val backdrop = rememberGraphicsLayer()
    var sourceOrigin by remember { mutableStateOf(Offset.Zero) }
    val glass = LocalLiquidGlass.current && android.os.Build.VERSION.SDK_INT >= 31 && tabs.any { it.route == currentRoute }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        com.aumakua.app.ui.components.PageReloadHost(backStackEntry?.id) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.fillMaxSize()
                .onGloballyPositioned { sourceOrigin = it.positionInRoot() }
                .drawWithContent {
                    if (glass) {
                        backdrop.record { this@drawWithContent.drawContent() }
                        drawLayer(backdrop)
                    } else drawContent()
                },
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    container = container,
                    onPreview = { url ->
                        val profile = com.aumakua.app.engine.LinkParser.profileUsername(url)
                        navController.navigate(if (profile != null) "profile/$profile" else Routes.preview(url))
                    },
                    onFavorites = { navController.navigate("favorites") { launchSingleTop = true } },
                    onBatch = { navController.navigate("batch") },
                    onMusicSearch = { query -> navController.navigate("music/" + android.net.Uri.encode(query)) },
                    onCollections = { navController.navigate("collections") },
                    onOpenMonitor = { navController.navigate(Routes.MONITOR) },
                    onOpenArchive = { navController.navigate(Routes.ARCHIVE) },
                    onOpenDownloads = { navController.navigate(Routes.DOWNLOADS) },
                )
            }
            composable("music/{query}", arguments = listOf(navArgument("query") { type = NavType.StringType })) { entry ->
                com.aumakua.app.ui.music.MusicSearchScreen(container, entry.arguments?.getString("query").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onDownloads = { navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true } },
                    onPreview = { navController.navigate(Routes.preview(it)) })
            }
            composable(
                route = Routes.PREVIEW,
                arguments = listOf(navArgument("url") { type = NavType.StringType }),
            ) { entry ->
                // Navigation already decodes the path argument once. Decoding again
                // corrupts literal + / % escapes and can throw on shared URLs.
                val raw = entry.arguments?.getString("url").orEmpty()
                if (com.aumakua.app.engine.ServiceLinks.parse(raw) != null) {
                    com.aumakua.app.ui.preview.ExternalPreviewScreen(container, raw,
                        onBack = { navController.popBackStack() }, onDownloads = { navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true } }, onSearch = ::search)
                } else PreviewScreen(
                    container = container,
                    url = raw,
                    onBack = { navController.popBackStack() },
                    onOpenLogin = { navController.navigate(Routes.LOGIN) },
                    onOpenMonitorPrefilled = { username ->
                        navController.navigate("profile/$username")
                    },
                    onDownloadStarted = { navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true } }, onSearch = ::search,
                )
            }
            composable("profile/{username}", arguments = listOf(navArgument("username") { type = NavType.StringType })) { entry ->
                BrowserScreen(container, entry.arguments?.getString("username"),
                    onBack = { navController.popBackStack() },
                    onLogin = { navController.navigate(Routes.LOGIN) },
                    onPreview = ::search,
                    onMonitor = { MonitorPrefilledHolder.username.value = it; navController.navigate(Routes.MONITOR) },
                    onDownloads = { navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true } })
            }
            composable("favorites") {
                com.aumakua.app.ui.browser.FavoritesScreen(container, { navController.popBackStack() }, ::search)
            }
            composable("batch") {
                com.aumakua.app.ui.batch.BatchScreen(container, onBack = { navController.popBackStack() },
                    onQueued = { navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true } }, onOpenProfile = ::search)
            }
            composable("collections") {
                BrowserScreen(container, null, onBack = { navController.popBackStack() },
                    onLogin = { navController.navigate(Routes.LOGIN) },
                    onPreview = ::search,
                    onMonitor = { MonitorPrefilledHolder.username.value = it; navController.navigate(Routes.MONITOR) },
                    onDownloads = { navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true } })
            }
            composable(Routes.DOWNLOADS) {
                DownloadsScreen(container = container)
            }
            composable(Routes.MONITOR) {
                MonitorScreen(
                    container = container,
                    onOpenPage = { id -> navController.navigate(Routes.monitorDetail(id)) },
                    onEditSchedule = { id -> navController.navigate(Routes.scheduleEdit(id)) },
                    onOpenLogin = { navController.navigate(Routes.LOGIN) },
                    onPreview = ::search,
                )
            }
            composable(
                route = Routes.MONITOR_DETAIL,
                arguments = listOf(navArgument("pageId") { type = NavType.LongType }),
            ) { entry ->
                MonitorDetailScreen(
                    container = container,
                    pageId = entry.arguments?.getLong("pageId") ?: -1L,
                    onBack = { navController.popBackStack() },
                    onOpenLogin = { navController.navigate(Routes.LOGIN) },
                    onDownloadStarted = { navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true } },
                )
            }
            composable(
                route = Routes.SCHEDULE_EDIT,
                arguments = listOf(navArgument("scheduleId") { type = NavType.LongType }),
            ) { entry ->
                ScheduleEditScreen(
                    container = container,
                    scheduleId = entry.arguments?.getLong("scheduleId") ?: -1L,
                    onDone = { navController.popBackStack() },
                )
            }
            composable(Routes.ARCHIVE) {
                ArchiveScreen(container = container, onOpenProfile = ::search)
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    onThemeChanged = onThemeChanged,
                    onOpenLogin = { navController.navigate(Routes.LOGIN) },
                )
            }
            composable(Routes.LOGIN) {
                LoginScreen(
                    container = container,
                    onDone = { navController.popBackStack() },
                )
            }
        }
        }
        if (tabs.any { it.route == currentRoute }) {
            MusicNavigation(tabs, currentRoute, backdrop, sourceOrigin,
                modifier = Modifier.align(Alignment.BottomCenter)) { tab ->
                selectRoot(tab.route)
            }
        }
    }
    // Register after NavHost so root Back policy takes priority over its saved stack.
    BackHandler(enabled = currentRoute != Routes.HOME && tabs.any { it.route == currentRoute }) {
        if (!navController.popBackStack()) selectRoot(Routes.HOME)
    }

}

/** One-shot prefilled username for the Monitor "add page" flow. */
object MonitorPrefilledHolder {
    val username = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}
