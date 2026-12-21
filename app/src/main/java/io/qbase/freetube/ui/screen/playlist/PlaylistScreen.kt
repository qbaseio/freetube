package io.qbase.freetube.ui.screen.playlist

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.TextButton
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import io.qbase.freetube.ui.download.BatchDownloadSheetHost
import io.qbase.freetube.ui.download.DownloadSheetEvents
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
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
import io.qbase.freetube.ui.theme.FreeTubeTheme

/**
 * A YouTube playlist, laid out like YouTube's: a dark header over the blurred thumbnail with Play, Save to library
 * and Share, then the videos. The top bar takes the playlist name once the header scrolls away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    actions: BrowseActions,
    onBack: () -> Unit,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val items = viewModel.items.collectAsLazyPagingItems()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val batch by viewModel.batch.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val emptyText = stringResource(R.string.playlist_empty)
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbar.showSnackbar(
                when (event) {
                    is PlaylistEvent.Saved ->
                        resources.getQuantityString(R.plurals.playlist_saved, event.count, event.count, event.name)
                    is PlaylistEvent.SaveFailed -> resources.getString(R.string.playlist_save_failed)
                },
            )
        }
    }
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.playlist_share_chooser)
    val share = { playlist: PlaylistDetail ->
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, playlist.name)
            .putExtra(Intent.EXTRA_TEXT, playlist.url)
        context.startActivity(Intent.createChooser(send, shareTitle))
    }
    // As in YouTube, Play and a tapped video both open the video page with the playlist panel open.
    val playFrom = { video: ListItem.Video? ->
        val loaded = items.itemSnapshotList.items
        val start = video ?: loaded.filterIsInstance<ListItem.Video>().firstOrNull()
        viewModel.playFrom(loaded, start?.video)
        start?.let { actions.openPlaylistVideo(it.video.id) }
        Unit
    }
    val listState = rememberLazyListState()
    // Past the header once less of it shows than the top bar covers.
    val barHeight = with(LocalDensity.current) { TopAppBarDefaults.TopAppBarExpandedHeight.roundToPx() }
    val pastHeader by remember(barHeight) {
        derivedStateOf {
            val header = listState.layoutInfo.visibleItemsInfo.firstOrNull()
            header == null || header.index > 0 || header.offset + header.size < barHeight
        }
    }
    val loaded = state as? PlaylistUiState.Loaded
    // Selecting episodes for a batch download (DESIGN.md §6.2): Back ends it first.
    BackHandler(enabled = selection.active, onBack = viewModel::clearSelection)
    DownloadSheetEvents(viewModel.downloadSheet, snackbar)
    batch?.let {
        BatchDownloadSheetHost(
            videos = it.videos,
            choices = it.choices,
            controller = viewModel.downloadSheet,
            onDismiss = viewModel::closeBatch,
            onDone = viewModel::clearSelection,
        )
    }
    val loadedVideoIds = {
        items.itemSnapshotList.items.filterIsInstance<ListItem.Video>().map { it.video.id }
    }

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            PlaylistUiState.Loading -> FullScreenLoading()
            is PlaylistUiState.Error -> FullScreenError(s.error, onRetry = viewModel::load)
            is PlaylistUiState.Loaded -> LazyColumn(
                state = listState,
                // Room for the Download bar while selecting.
                contentPadding = PaddingValues(bottom = if (selection.active) 88.dp else 16.dp),
            ) {
                item(key = "header") {
                    PlaylistHeader(
                        s.playlist,
                        actions,
                        saving = saving,
                        enabled = !selection.active,
                        onPlay = { playFrom(null) },
                        onSave = viewModel::saveToLibrary,
                        onShare = { share(s.playlist) },
                    )
                }
                pagedItems(items, key = ListItem::url, emptyText = emptyText) { item ->
                    if (item is ListItem.Video) {
                        val id = item.video.id
                        VideoRow(
                            item.video,
                            onClick = { if (selection.active) viewModel.toggleSelected(id) else playFrom(item) },
                            onMenu = { actions.openVideoMenu(item.video) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.longPress(loadedVideoIds(), id)
                            },
                            selected = if (selection.active) id in selection.ids else null,
                        )
                    } else {
                        ListItemRow(item, actions)
                    }
                }
            }
        }
        // Over the dark header the bar is see-through with light icons; past it, a plain bar with the name.
        val overHeader = loaded != null && !pastHeader && !selection.active
        val bar = @Composable {
            TopAppBar(
                title = {
                    if (loaded != null && pastHeader) {
                        Text(loaded.playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (loaded != null) {
                        IconButton(onClick = { share(loaded.playlist) }) {
                            Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.action_share))
                        }
                    }
                },
                colors = if (overHeader) {
                    TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                } else {
                    TopAppBarDefaults.topAppBarColors()
                },
            )
        }
        when {
            selection.active -> SelectionBar(selection.ids.size, onExit = viewModel::clearSelection)
            overHeader -> FreeTubeTheme(darkTheme = true, bar)
            else -> bar()
        }
        if (selection.active) {
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), tonalElevation = 3.dp, shadowElevation = 3.dp) {
                Button(
                    onClick = { viewModel.openBatch(items.itemSnapshotList.items) },
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.selection_download, selection.ids.size))
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (selection.active) 72.dp else 0.dp))
    }
}

/** The top bar while selecting episodes: exit, and how many are selected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(count: Int, onExit: () -> Unit) {
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.selection_count, count, count)) },
        navigationIcon = {
            IconButton(onClick = onExit) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.selection_exit))
            }
        },
        actions = { TextButton(onClick = onExit) { Text(stringResource(R.string.selection_clear)) } },
    )
}

@Composable
private fun PlaylistHeader(
    playlist: PlaylistDetail,
    actions: BrowseActions,
    saving: Boolean,
    enabled: Boolean,
    onPlay: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    // Dark whatever the app theme, as in YouTube: the blurred thumbnail sets the mood.
    FreeTubeTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Box {
                AsyncImage(
                    model = playlist.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().blur(48.dp),
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.35f), MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)),
                            ),
                        ),
                )
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 16.dp)) {
                    VideoThumbnail(
                        playlist.thumbnailUrl,
                        Modifier.fillMaxWidth(0.7f).align(Alignment.CenterHorizontally),
                    )
                    Text(
                        playlist.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    playlist.uploaderName?.let { name ->
                        val url = playlist.uploaderUrl
                        Text(
                            name,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier
                                .clickable(enabled = url != null) { url?.let(actions.openChannel) }
                                .padding(vertical = 6.dp),
                        )
                    }
                    playlist.videoCount?.let {
                        Text(videoCountText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (playlist.description.content.isNotBlank()) {
                        ExpandableRichText(playlist.description, Modifier.padding(top = 8.dp), collapsedLines = 2)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // primary is white in the dark theme: a white pill with black text, like YouTube's Play.
                        Button(onClick = onPlay, enabled = enabled, modifier = Modifier.weight(1f)) {
                            Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_play))
                        }
                        FilledTonalIconButton(onClick = onSave, enabled = enabled && !saving) {
                            if (saving) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    painterResource(R.drawable.ic_playlist_add),
                                    contentDescription = stringResource(R.string.playlist_save_to_library),
                                )
                            }
                        }
                        FilledTonalIconButton(onClick = onShare, enabled = enabled) {
                            Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.action_share))
                        }
                    }
                }
            }
        }
    }
}
