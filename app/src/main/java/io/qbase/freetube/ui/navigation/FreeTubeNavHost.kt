package io.qbase.freetube.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.qbase.freetube.core.model.LinkTarget
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.ui.download.DownloadSheetEvents
import io.qbase.freetube.ui.download.DownloadSheetHost
import io.qbase.freetube.ui.download.MenuDownloadViewModel
import io.qbase.freetube.ui.library.LibraryActionEvent
import io.qbase.freetube.ui.library.LibraryActionsViewModel
import io.qbase.freetube.ui.library.SaveToPlaylistHost
import io.qbase.freetube.ui.library.VideoActionsSheet
import io.qbase.freetube.ui.player.QueueSheet
import io.qbase.freetube.ui.player.rememberIsInPip
import io.qbase.freetube.ui.player.labelRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.platform.LocalResources
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.qbase.freetube.player.MediaItems
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.ui.player.LocalFullscreen
import io.qbase.freetube.ui.player.MiniPlayer
import io.qbase.freetube.ui.player.rememberPlayerObservation
import io.qbase.freetube.R
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.screen.channel.ChannelScreen
import io.qbase.freetube.ui.screen.debug.ExtractorDebugScreen
import io.qbase.freetube.ui.screen.feed.FeedScreen
import io.qbase.freetube.ui.screen.home.HomeScreen
import io.qbase.freetube.ui.screen.downloads.DownloadPlaylistScreen
import io.qbase.freetube.ui.screen.downloads.DownloadsScreen
import io.qbase.freetube.ui.screen.library.HistoryScreen
import io.qbase.freetube.ui.screen.library.LibraryScreen
import io.qbase.freetube.ui.screen.library.LocalPlaylistScreen
import io.qbase.freetube.ui.screen.library.SubscriptionsScreen
import io.qbase.freetube.ui.screen.logs.LogsScreen
import io.qbase.freetube.ui.screen.playlist.PlaylistScreen
import io.qbase.freetube.ui.screen.search.SearchScreen
import io.qbase.freetube.ui.screen.settings.LicensesScreen
import io.qbase.freetube.ui.screen.settings.SettingsScreen
import io.qbase.freetube.ui.screen.video.VideoDetailScreen
import kotlinx.serialization.Serializable

// Tab graphs: each bottom-navigation tab is a nested graph with its own back stack.
@Serializable data object HomeGraph
@Serializable data object SubscriptionsGraph
@Serializable data object DownloadsGraph
@Serializable data object LibraryGraph
@Serializable data object LogsGraph

// Tab start destinations.
@Serializable data object HomeRoute
@Serializable data object FeedRoute
@Serializable data object DownloadsRoute
@Serializable data object LibraryRoute
@Serializable data object LogsRoute

/** A download playlist in the Downloads tab (DESIGN.md §6.8): its folder name, null for Unsorted. */
@Serializable data class DownloadPlaylistRoute(val name: String? = null)

// Browse destinations, available inside every browsing tab.
@Serializable data object SearchRoute
/**
 * [showPlaylist]: open with the playlist panel shown (started from a playlist page, or following the playlist from
 * an open panel). [slidePlaylistIn]: the panel slides up when it appears (started from a playlist page).
 */
@Serializable data class VideoRoute(val id: String, val showPlaylist: Boolean = false, val slidePlaylistIn: Boolean = false)
@Serializable data class ChannelRoute(val url: String)
@Serializable data class PlaylistRoute(val url: String)

// Library pages.
@Serializable data object HistoryRoute
@Serializable data object SubscriptionsRoute
@Serializable data class LocalPlaylistRoute(val id: Long)

// Settings, reached from the top bar of Home and Library.
@Serializable data object SettingsRoute
@Serializable data object LicensesRoute

@Serializable data object ExtractorDebugRoute

private enum class Tab(
    val graph: Any,
    val start: Any,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    /** Drawn while the tab is selected: filled, as YouTube's bar does, where a filled variant exists. */
    @param:DrawableRes val selectedIcon: Int = icon,
) {
    HOME(HomeGraph, HomeRoute, R.string.nav_home, R.drawable.ic_home_outlined, R.drawable.ic_home),
    SUBSCRIPTIONS(SubscriptionsGraph, FeedRoute, R.string.nav_subscriptions, R.drawable.ic_subscriptions, R.drawable.ic_subscriptions_filled),
    DOWNLOADS(DownloadsGraph, DownloadsRoute, R.string.nav_downloads, R.drawable.ic_download),
    LIBRARY(LibraryGraph, LibraryRoute, R.string.nav_you, R.drawable.ic_account_circle, R.drawable.ic_account_circle_filled),

    /** Only while in-app logging is on (DESIGN.md §15.3). */
    LOGGING(LogsGraph, LogsRoute, R.string.nav_logging, R.drawable.ic_bug_report),
}

/** A link to open; [seq] distinguishes repeated requests for the same link. */
data class LinkRequest(val target: LinkTarget?, val seq: Int)

@Composable
fun FreeTubeNavHost(
    playerConnection: PlayerConnection,
    modifier: Modifier = Modifier,
    /** Incremented to switch to the Downloads tab (from a download notification). */
    openDownloadsRequest: Int = 0,
    /** A link opened with, or shared to, the app; a new [LinkRequest.seq] opens it. */
    openLinkRequest: LinkRequest? = null,
    /** Shows the Logging tab (setting `debug.loggingEnabled`); null until the setting has loaded. */
    showLoggingTab: Boolean? = false,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val controller by playerConnection.controller.collectAsStateWithLifecycle()
    val fullscreen = remember { mutableStateOf(false) }
    // In picture-in-picture only the video page's player shows.
    val inPip = rememberIsInPip()
    LaunchedEffect(openDownloadsRequest) {
        if (openDownloadsRequest > 0) navController.selectTab(Tab.DOWNLOADS, alreadySelected = false)
    }
    // Logging was turned off while its tab was open.
    LaunchedEffect(showLoggingTab) {
        if (showLoggingTab == false && navController.currentDestination?.hierarchy?.any { it.hasRoute(LogsGraph::class) } == true) {
            navController.selectTab(Tab.HOME, alreadySelected = false)
        }
    }
    // Video menu, save-to-playlist and queue, shared by every screen.
    val libraryActions: LibraryActionsViewModel = hiltViewModel()
    val menuDownload: MenuDownloadViewModel = hiltViewModel()
    val menuDownloadState by menuDownload.state.collectAsStateWithLifecycle()
    var menuVideo by remember { mutableStateOf<VideoSummary?>(null) }
    var saveVideo by remember { mutableStateOf<VideoSummary?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val queuedNext = stringResource(R.string.queued_next)
    val queuedLast = stringResource(R.string.queued_last)
    val savedTo = stringResource(R.string.saved_to_playlist)
    val linkNotSupported = stringResource(R.string.link_not_supported)
    // SponsorBlock auto-skips (done by the service), with Undo, while the app is visible.
    val lastSkip by playerConnection.lastSkip.collectAsStateWithLifecycle()
    val skippedText = stringResource(R.string.segment_skipped)
    val undoText = stringResource(R.string.action_undo)
    val resources = LocalResources.current
    LaunchedEffect(lastSkip?.seq) {
        val skip = lastSkip ?: return@LaunchedEffect
        // Skips from while the app was in the background are old news.
        if (System.currentTimeMillis() - skip.atEpochMs > 3_000) return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showSnackbar(
            skippedText.format(resources.getString(skip.category.labelRes())),
            actionLabel = undoText,
            // Long enough to react to a skip you didn't want.
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed) playerConnection.undoSkip()
    }
    LaunchedEffect(openLinkRequest?.seq) {
        val request = openLinkRequest ?: return@LaunchedEffect
        val target = request.target
        if (target == null) {
            snackbar.showSnackbar(linkNotSupported)
            return@LaunchedEffect
        }
        // Open it in the current tab, unless that tab has no browse pages (Downloads, Logging).
        val hierarchy = currentDestination?.hierarchy
        if (hierarchy == null || hierarchy.any { it.hasRoute(DownloadsGraph::class) || it.hasRoute(LogsGraph::class) }) {
            navController.selectTab(Tab.HOME, alreadySelected = false)
        }
        navController.navigate(
            when (target) {
                is LinkTarget.Video -> VideoRoute(target.id)
                is LinkTarget.Channel -> ChannelRoute(target.url)
                is LinkTarget.Playlist -> PlaylistRoute(target.url)
            },
        )
    }
    LaunchedEffect(libraryActions) {
        libraryActions.events.collect { event ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(
                when (event) {
                    LibraryActionEvent.QueuedNext -> queuedNext
                    LibraryActionEvent.QueuedLast -> queuedLast
                    is LibraryActionEvent.Saved -> savedTo.format(event.playlistName)
                },
            )
        }
    }
    val actions = remember(navController) {
        BrowseActions(
            openVideo = { navController.navigate(VideoRoute(it)) },
            openChannel = { navController.navigate(ChannelRoute(it)) },
            openPlaylist = { navController.navigate(PlaylistRoute(it)) },
            openVideoMenu = { menuVideo = it },
            saveToPlaylist = { saveVideo = it },
            replaceVideo = { id, showPlaylist ->
                navController.navigate(VideoRoute(id, showPlaylist)) {
                    popUpTo<VideoRoute> { inclusive = true }
                }
            },
            openPlaylistVideo = { navController.navigate(VideoRoute(it, showPlaylist = true, slidePlaylistIn = true)) },
        )
    }
    menuVideo?.let { video ->
        VideoActionsSheet(
            video = video,
            onDownload = {
                menuVideo = null
                menuDownload.open(video)
            },
            onPlayNext = {
                menuVideo = null
                libraryActions.playNext(video)
            },
            onAddToQueue = {
                menuVideo = null
                libraryActions.addToQueue(video)
            },
            onSave = {
                menuVideo = null
                saveVideo = video
            },
            onDismiss = { menuVideo = null },
        )
    }
    DownloadSheetEvents(menuDownload.downloadSheet, snackbar)
    menuDownloadState?.let { download ->
        DownloadSheetHost(
            video = download.video,
            choices = download.choices,
            controller = menuDownload.downloadSheet,
            onDismiss = menuDownload::close,
            error = download.error,
            onRetry = menuDownload::retry,
        )
    }
    saveVideo?.let { video -> SaveToPlaylistHost(video, libraryActions, onClose = { saveVideo = null }) }
    if (showQueue) {
        controller?.let { QueueSheet(it, onOpenVideo = actions.openVideo, onDismiss = { showQueue = false }) }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        // Full screen video also covers the display cutout.
        contentWindowInsets = if (fullscreen.value || inPip) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
        bottomBar = {
            if (fullscreen.value || inPip) return@Scaffold
            // As YouTube's watch page, a video page covers the whole screen: no mini player, no tabs.
            if (currentDestination?.hasRoute(VideoRoute::class) == true) return@Scaffold
            Column {
                controller?.let { player ->
                    MiniPlayerSlot(
                        player = player,
                        onOpen = { id -> if (MediaItems.isVideoId(id)) actions.openVideo(id) },
                        onOpenQueue = { showQueue = true },
                        onClose = playerConnection::stop,
                    )
                }
                // YouTube-style bar: a hairline on top, no selection pill, a filled icon for the selected tab.
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    val itemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onSurface,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurface,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                        indicatorColor = Color.Transparent,
                    )
                    Tab.entries.filter { it != Tab.LOGGING || showLoggingTab == true }.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { it.hasRoute(tab.graph::class) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navController.selectTab(tab, alreadySelected = selected) },
                            icon = {
                                Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null)
                            },
                            label = { Text(stringResource(tab.label), style = MaterialTheme.typography.labelSmall) },
                            colors = itemColors,
                        )
                    }
                }
            }
        },
    ) { padding ->
        CompositionLocalProvider(LocalFullscreen provides fullscreen) {
            NavHost(
                navController = navController,
                startDestination = HomeGraph,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            ) {
                navigation<HomeGraph>(startDestination = HomeRoute) {
                    composable<HomeRoute> {
                        HomeScreen(
                            actions,
                            onOpenSearch = { navController.navigate(SearchRoute) },
                            onOpenSettings = { navController.navigate(SettingsRoute) },
                            onOpenExtractorDebug = { navController.navigate(ExtractorDebugRoute) },
                        )
                    }
                    settingsDestinations(navController)
                    composable<ExtractorDebugRoute> { ExtractorDebugScreen(onBack = navController::popBackStack) }
                    browseDestinations(navController, actions)
                }
                navigation<SubscriptionsGraph>(startDestination = FeedRoute) {
                    composable<FeedRoute> {
                        FeedScreen(
                            actions,
                            onOpenSearch = { navController.navigate(SearchRoute) },
                            onOpenSettings = { navController.navigate(SettingsRoute) },
                            onOpenAllSubscriptions = { navController.navigate(SubscriptionsRoute) },
                        )
                    }
                    settingsDestinations(navController)
                    composable<SubscriptionsRoute> { SubscriptionsScreen(actions, onBack = navController::popBackStack) }
                    browseDestinations(navController, actions)
                }
                navigation<DownloadsGraph>(startDestination = DownloadsRoute) {
                    composable<DownloadsRoute> {
                        DownloadsScreen(onOpenPlaylist = { navController.navigate(DownloadPlaylistRoute(it)) })
                    }
                    composable<DownloadPlaylistRoute> { DownloadPlaylistScreen(onBack = navController::popBackStack) }
                }
                navigation<LibraryGraph>(startDestination = LibraryRoute) {
                    composable<LibraryRoute> {
                        LibraryScreen(
                            actions = actions,
                            onOpenHistory = { navController.navigate(HistoryRoute) },
                            onOpenSubscriptions = { navController.navigate(SubscriptionsRoute) },
                            onOpenPlaylist = { navController.navigate(LocalPlaylistRoute(it)) },
                            onOpenSettings = { navController.navigate(SettingsRoute) },
                        )
                    }
                    settingsDestinations(navController)
                    composable<HistoryRoute> { HistoryScreen(actions, onBack = navController::popBackStack) }
                    composable<SubscriptionsRoute> { SubscriptionsScreen(actions, onBack = navController::popBackStack) }
                    composable<LocalPlaylistRoute> { LocalPlaylistScreen(actions, onBack = navController::popBackStack) }
                    browseDestinations(navController, actions)
                }
                navigation<LogsGraph>(startDestination = LogsRoute) {
                    composable<LogsRoute> { LogsScreen() }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerSlot(
    player: Player,
    onOpen: (String) -> Unit,
    onOpenQueue: () -> Unit,
    onClose: () -> Unit,
) {
    rememberPlayerObservation(player).mediaId ?: return
    MiniPlayer(player, onOpen = onOpen, onOpenQueue = onOpenQueue, onClose = onClose)
}

/**
 * Search and the video, channel and playlist pages. They are registered in each tab's graph so that opening them
 * stays inside the current tab's back stack.
 */
private fun NavGraphBuilder.browseDestinations(navController: NavController, actions: BrowseActions) {
    composable<SearchRoute> { SearchScreen(actions, onBack = navController::popBackStack) }
    composable<VideoRoute> { VideoDetailScreen(actions, onBack = navController::popBackStack) }
    composable<ChannelRoute> { ChannelScreen(actions, onBack = navController::popBackStack) }
    composable<PlaylistRoute> { PlaylistScreen(actions, onBack = navController::popBackStack) }
}

private fun NavGraphBuilder.settingsDestinations(navController: NavController) {
    composable<SettingsRoute> {
        SettingsScreen(onBack = navController::popBackStack, onOpenLicenses = { navController.navigate(LicensesRoute) })
    }
    composable<LicensesRoute> { LicensesScreen(onBack = navController::popBackStack) }
}

/** Switches tabs keeping each tab's back stack; tapping the current tab returns to its start screen. */
private fun NavController.selectTab(tab: Tab, alreadySelected: Boolean) {
    if (alreadySelected) {
        // Pop to the tab's start screen, not to its graph: popping to the graph would also remove the
        // start screen, and later tab switches could no longer save this tab's back stack.
        popBackStack(tab.start, inclusive = false)
        return
    }
    navigate(tab.graph) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
