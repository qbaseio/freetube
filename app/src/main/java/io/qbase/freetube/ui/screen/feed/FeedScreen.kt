package io.qbase.freetube.ui.screen.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.R
import io.qbase.freetube.core.model.Subscription
import io.qbase.freetube.ui.components.Avatar
import io.qbase.freetube.ui.components.BrandTopBar
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.LoadingState
import io.qbase.freetube.ui.components.MessageState
import io.qbase.freetube.ui.components.VideoCard

/**
 * The Subscriptions tab (DESIGN.md §5.4), laid out like YouTube's: a row of subscribed channels with
 * an "All" link to the subscriptions page, then the newest uploads.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    actions: BrowseActions,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAllSubscriptions: () -> Unit,
    viewModel: FeedViewModel = hiltViewModel(),
) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val lastRefresh by viewModel.lastRefresh.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onVisible()
        onStopOrDispose {}
    }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            BrandTopBar(
                onOpenSearch = onOpenSearch,
                onOpenSettings = onOpenSettings,
                title = stringResource(R.string.nav_subscriptions),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        val noSubscriptions = stringResource(R.string.feed_no_subscriptions)
        val feedEmpty = stringResource(R.string.feed_empty)
        val failed = lastRefresh?.failed ?: 0
        val failedText = pluralStringResource(R.plurals.feed_failed, failed, failed)
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { viewModel.refreshFeed(force = true) },
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                val subscribed = channels
                val videos = feed
                when {
                    subscribed == null -> item(key = "loading") { LoadingState() }
                    subscribed.isEmpty() -> item(key = "no-subscriptions") { MessageState(noSubscriptions) }
                    else -> {
                        item(key = "channels") {
                            ChannelStrip(subscribed, onOpenChannel = actions.openChannel, onOpenAll = onOpenAllSubscriptions)
                        }
                        when {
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
                    }
                }
            }
        }
    }
}

/** Subscribed channels as avatars with names, and "All" at the end. */
@Composable
private fun ChannelStrip(channels: List<Subscription>, onOpenChannel: (String) -> Unit, onOpenAll: () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(channels, key = { it.url }) { channel ->
                Column(
                    Modifier
                        .width(72.dp)
                        .clickable { onOpenChannel(channel.url) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Avatar(channel.avatarUrl, Modifier.size(56.dp))
                    Text(
                        channel.name,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        TextButton(onClick = onOpenAll) {
            Text(stringResource(R.string.subscriptions_all), fontWeight = FontWeight.Bold)
        }
    }
}
