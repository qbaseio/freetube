package io.qbase.freetube.ui.screen.channel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import io.qbase.freetube.R
import io.qbase.freetube.core.model.ChannelDetail
import io.qbase.freetube.core.model.ChannelTabKind
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.ui.components.Avatar
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.FullScreenError
import io.qbase.freetube.ui.components.FullScreenLoading
import io.qbase.freetube.ui.components.ListItemRow
import io.qbase.freetube.ui.components.SubscribeButton
import io.qbase.freetube.ui.components.VerifiedBadge
import io.qbase.freetube.ui.components.pagedItems
import io.qbase.freetube.ui.components.subscriberCountText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    actions: BrowseActions,
    onBack: () -> Unit,
    viewModel: ChannelViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val tabItems = viewModel.tabItems.collectAsLazyPagingItems()
    val subscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    (state as? ChannelUiState.Loaded)?.let {
                        Text(it.channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (val s = state) {
                ChannelUiState.Loading -> FullScreenLoading()
                is ChannelUiState.Error -> FullScreenError(s.error, onRetry = viewModel::load)
                is ChannelUiState.Loaded -> ChannelContent(
                    channel = s.channel,
                    subscribed = subscribed,
                    onToggleSubscription = viewModel::toggleSubscription,
                    selectedTab = selectedTab,
                    onSelectTab = viewModel::selectTab,
                    tabItems = tabItems,
                    actions = actions,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelContent(
    channel: ChannelDetail,
    subscribed: Boolean,
    onToggleSubscription: () -> Unit,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    tabItems: LazyPagingItems<ListItem>,
    actions: BrowseActions,
) {
    val emptyText = stringResource(R.string.channel_tab_empty)
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "header") { ChannelHeader(channel, subscribed, onToggleSubscription) }
        if (channel.tabs.isNotEmpty()) {
            stickyHeader(key = "tabs") {
                PrimaryScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 16.dp) {
                    channel.tabs.forEachIndexed { index, tab ->
                        Tab(
                            selected = index == selectedTab,
                            onClick = { onSelectTab(index) },
                            text = { Text(stringResource(tab.kind.label)) },
                        )
                    }
                }
            }
            pagedItems(tabItems, key = ListItem::url, emptyText = emptyText) { ListItemRow(it, actions) }
        }
    }
}

@Composable
private fun ChannelHeader(channel: ChannelDetail, subscribed: Boolean, onToggleSubscription: () -> Unit) {
    Column {
        if (channel.bannerUrl != null) {
            AsyncImage(
                model = channel.bannerUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Avatar(channel.avatarUrl, Modifier.size(64.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(channel.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (channel.isVerified) VerifiedBadge()
                }
                channel.subscriberCount?.let {
                    Text(
                        subscriberCountText(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SubscribeButton(subscribed, onToggleSubscription)
        }
        channel.description?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
    }
}

private val ChannelTabKind.label
    get() = when (this) {
        ChannelTabKind.VIDEOS -> R.string.channel_tab_videos
        ChannelTabKind.SHORTS -> R.string.channel_tab_shorts
        ChannelTabKind.LIVE -> R.string.channel_tab_live
        ChannelTabKind.PLAYLISTS -> R.string.channel_tab_playlists
        ChannelTabKind.PODCASTS -> R.string.channel_tab_podcasts
    }
