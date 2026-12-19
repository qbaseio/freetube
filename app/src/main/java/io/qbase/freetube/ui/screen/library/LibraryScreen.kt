package io.qbase.freetube.ui.screen.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.R
import io.qbase.freetube.core.model.HistoryEntry
import io.qbase.freetube.core.model.LocalPlaylist
import io.qbase.freetube.core.model.Subscription
import io.qbase.freetube.ui.account.YoutubeAccountRow
import io.qbase.freetube.ui.components.Avatar
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.FullScreenLoading
import io.qbase.freetube.ui.components.SettingsButton
import io.qbase.freetube.ui.components.VideoThumbnail
import io.qbase.freetube.ui.components.videoCountText
import io.qbase.freetube.ui.library.PlaylistNameDialog

/** Library tab: the optional YouTube account, recent history, subscriptions and local playlists. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    actions: BrowseActions,
    onOpenHistory: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        PlaylistNameDialog(
            title = stringResource(R.string.action_new_playlist),
            confirm = stringResource(R.string.action_create),
            onConfirm = {
                creating = false
                viewModel.createPlaylist(it)
            },
            onDismiss = { creating = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.nav_you)) }, actions = { SettingsButton(onOpenSettings) })
        },
    ) { padding ->
        if (!state.loaded) {
            FullScreenLoading()
            return@Scaffold
        }
        val emptyHistory = stringResource(R.string.library_empty_history)
        val emptySubscriptions = stringResource(R.string.library_empty_subscriptions)
        val emptyPlaylists = stringResource(R.string.library_empty_playlists)
        val historyTitle = stringResource(R.string.library_history)
        val subscriptionsTitle = stringResource(R.string.library_subscriptions)
        val playlistsTitle = stringResource(R.string.library_playlists)
        val seeAll = stringResource(R.string.action_see_all)
        val newPlaylist = stringResource(R.string.action_new_playlist)
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "account") { YoutubeAccountRow(account, onSignOut = viewModel::signOut) }
            item(key = "history-header") {
                SectionHeader(historyTitle, seeAll.takeIf { state.recentHistory.isNotEmpty() }, onOpenHistory)
            }
            item(key = "history") {
                if (state.recentHistory.isEmpty()) {
                    EmptyHint(emptyHistory)
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.recentHistory, key = { it.video.id }) { entry ->
                            HistoryCard(entry, onClick = { actions.openVideo(entry.video.id) })
                        }
                    }
                }
            }
            item(key = "subscriptions-header") {
                SectionHeader(subscriptionsTitle, seeAll.takeIf { state.subscriptions.isNotEmpty() }, onOpenSubscriptions)
            }
            item(key = "subscriptions") {
                if (state.subscriptions.isEmpty()) {
                    EmptyHint(emptySubscriptions)
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.subscriptions, key = { it.url }) { sub ->
                            SubscriptionChip(sub, onClick = { actions.openChannel(sub.url) })
                        }
                    }
                }
            }
            item(key = "playlists-header") { SectionHeader(playlistsTitle, newPlaylist) { creating = true } }
            if (state.playlists.isEmpty()) {
                item(key = "playlists-empty") { EmptyHint(emptyPlaylists) }
            }
            items(state.playlists, key = { "playlist-${it.id}" }) { playlist ->
                LocalPlaylistRow(playlist, onClick = { onOpenPlaylist(playlist.id) })
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun HistoryCard(entry: HistoryEntry, onClick: () -> Unit) {
    Column(Modifier.width(160.dp).clickable(onClick = onClick)) {
        VideoThumbnail(entry.video.thumbnailUrl, Modifier.fillMaxWidth(), durationSec = entry.video.durationSec)
        entry.progress?.let {
            LinearProgressIndicator(
                progress = { it },
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(3.dp),
                drawStopIndicator = {},
            )
        }
        Text(
            entry.video.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun SubscriptionChip(subscription: Subscription, onClick: () -> Unit) {
    Column(
        Modifier.width(72.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(subscription.avatarUrl, Modifier.size(56.dp))
        Text(
            subscription.name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun LocalPlaylistRow(playlist: LocalPlaylist, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoThumbnail(
            url = playlist.thumbnailUrl,
            badgeOverride = videoCountText(playlist.videoCount.toLong()),
            modifier = Modifier.width(120.dp),
        )
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(painterResource(R.drawable.ic_playlist_play), contentDescription = null, modifier = Modifier.size(16.dp))
            Text(playlist.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
