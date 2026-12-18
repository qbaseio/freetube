package io.qbase.freetube.ui.screen.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import io.qbase.freetube.R
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.PlaylistDetail
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.ExpandableRichText
import io.qbase.freetube.ui.components.FullScreenError
import io.qbase.freetube.ui.components.FullScreenLoading
import io.qbase.freetube.ui.components.ListItemRow
import io.qbase.freetube.ui.components.VideoRow
import io.qbase.freetube.ui.components.VideoThumbnail
import io.qbase.freetube.ui.components.pagedItems
import io.qbase.freetube.ui.components.videoCountText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    actions: BrowseActions,
    onBack: () -> Unit,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val items = viewModel.items.collectAsLazyPagingItems()
    val emptyText = stringResource(R.string.playlist_empty)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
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
                PlaylistUiState.Loading -> FullScreenLoading()
                is PlaylistUiState.Error -> FullScreenError(s.error, onRetry = viewModel::load)
                is PlaylistUiState.Loaded -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    item(key = "header") {
                        PlaylistHeader(
                            s.playlist,
                            actions,
                            onPlayAll = {
                                val first = items.itemSnapshotList.items.filterIsInstance<ListItem.Video>().firstOrNull()
                                viewModel.playFrom(items.itemSnapshotList.items, first?.video)
                                first?.let { actions.openVideo(it.video.id) }
                            },
                        )
                    }
                    pagedItems(items, key = ListItem::url, emptyText = emptyText) { item ->
                        if (item is ListItem.Video) {
                            // As in YouTube, a tapped video plays the playlist from there.
                            VideoRow(
                                item.video,
                                onClick = {
                                    viewModel.playFrom(items.itemSnapshotList.items, item.video)
                                    actions.openVideo(item.video.id)
                                },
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

@Composable
private fun PlaylistHeader(playlist: PlaylistDetail, actions: BrowseActions, onPlayAll: () -> Unit) {
    Column(Modifier.padding(16.dp)) {
        VideoThumbnail(playlist.thumbnailUrl, Modifier.fillMaxWidth())
        Text(playlist.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        playlist.uploaderName?.let { name ->
            val url = playlist.uploaderUrl
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .clickable(enabled = url != null) { url?.let(actions.openChannel) }
                    .padding(vertical = 4.dp),
            )
        }
        playlist.videoCount?.let {
            Text(videoCountText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalButton(onClick = onPlayAll, modifier = Modifier.padding(top = 8.dp)) {
            Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_play_all))
        }
        if (playlist.description.content.isNotBlank()) {
            ExpandableRichText(playlist.description, Modifier.padding(top = 8.dp), collapsedLines = 2)
        }
    }
}
