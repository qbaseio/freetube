package io.qbase.freetube.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.paging.LoadState
import io.qbase.freetube.ui.components.LoadingState
import io.qbase.freetube.ui.components.MessageState
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import io.qbase.freetube.BuildConfig
import io.qbase.freetube.R
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.ListItemRow
import io.qbase.freetube.ui.components.SettingsButton
import io.qbase.freetube.ui.components.VideoCard
import io.qbase.freetube.ui.components.pagedItems

/** Home: the subscriptions feed (DESIGN.md §5.4) and YouTube's browse lists (kiosks). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    actions: BrowseActions,
    onOpenSettings: () -> Unit,
    onOpenExtractorDebug: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val kioskItems = viewModel.kioskItems.collectAsLazyPagingItems()
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val hasSubscriptions by viewModel.hasSubscriptions.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val lastRefresh by viewModel.lastRefresh.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onVisible()
        onStopOrDispose {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (BuildConfig.DEBUG) {
                        TextButton(onClick = onOpenExtractorDebug) { Text(stringResource(R.string.debug_menu)) }
                    }
                    SettingsButton(onOpenSettings)
                },
            )
        },
    ) { padding ->
        val section = selected ?: return@Scaffold
        val onFeed = section == HomeSection.Subscriptions
        val emptyText = stringResource(R.string.kiosk_empty)
        val noSubscriptions = stringResource(R.string.feed_no_subscriptions)
        val feedEmpty = stringResource(R.string.feed_empty)
        val failed = lastRefresh?.failed ?: 0
        val failedText = pluralStringResource(R.plurals.feed_failed, failed, failed)
        PullToRefreshBox(
            isRefreshing = if (onFeed) refreshing else kioskItems.loadState.refresh is LoadState.Loading && kioskItems.itemCount > 0,
            onRefresh = { if (onFeed) viewModel.refreshFeed(force = true) else kioskItems.refresh() },
            modifier = Modifier.padding(padding),
        ) {
            // A fresh list state per section, so switching categories starts at the top.
            key(section) {
                LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    item(key = "sections") {
                        SectionChips(viewModel.sections, section, onSelect = viewModel::select)
                    }
                    if (onFeed) {
                        val videos = feed
                        when {
                            !hasSubscriptions -> item(key = "no-subscriptions") { MessageState(noSubscriptions) }
                            videos == null || (videos.isEmpty() && refreshing) -> item(key = "loading") { LoadingState() }
                            videos.isEmpty() -> item(key = "empty") { MessageState(feedEmpty) }
                            else -> {
                                if (failed > 0 && !refreshing) {
                                    item(key = "failed") {
                                        Text(
                                            failedText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                                items(videos, key = { "feed-${it.id}" }) { video ->
                                    VideoCard(
                                        video,
                                        onClick = { actions.openVideo(video.id) },
                                        onMenu = { actions.openVideoMenu(video) },
                                    )
                                }
                            }
                        }
                    } else {
                        pagedItems(kioskItems, key = ListItem::url, emptyText = emptyText) { item ->
                            if (item is ListItem.Video) {
                                VideoCard(
                                    item.video,
                                    onClick = { actions.openVideo(item.video.id) },
                                    onMenu = { actions.openVideoMenu(item.video) },
                                )
                            } else {
                                ListItemRow(item, actions)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionChips(sections: List<HomeSection>, selected: HomeSection, onSelect: (HomeSection) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(sections) { section ->
            FilterChip(
                selected = section == selected,
                onClick = { onSelect(section) },
                label = {
                    Text(
                        when (section) {
                            HomeSection.Subscriptions -> stringResource(R.string.home_subscriptions)
                            is HomeSection.Browse -> stringResource(section.kiosk.label)
                        },
                    )
                },
            )
        }
    }
}

private val Kiosk.label
    get() = when (this) {
        Kiosk.LIVE -> R.string.kiosk_live
        Kiosk.GAMING -> R.string.kiosk_gaming
        Kiosk.MUSIC -> R.string.kiosk_music
        Kiosk.TRAILERS -> R.string.kiosk_trailers
        Kiosk.PODCASTS -> R.string.kiosk_podcasts
    }
