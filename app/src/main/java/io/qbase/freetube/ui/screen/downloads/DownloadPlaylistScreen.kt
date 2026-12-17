package io.qbase.freetube.ui.screen.downloads

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.R
import io.qbase.freetube.data.prefs.PlaylistSort
import io.qbase.freetube.download.storage.DownloadItem
import io.qbase.freetube.download.storage.DownloadPlaylist
import io.qbase.freetube.ui.components.FullScreenLoading
import io.qbase.freetube.ui.components.MessageState
import io.qbase.freetube.ui.components.VideoThumbnail
import io.qbase.freetube.ui.library.PlaylistNameDialog

/** A download playlist's page (DESIGN.md §6.8). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadPlaylistScreen(onBack: () -> Unit, viewModel: DownloadPlaylistViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var moving by remember { mutableStateOf<DownloadItem?>(null) }
    var movingToNew by remember { mutableStateOf<DownloadItem?>(null) }
    var deleting by remember { mutableStateOf<DownloadItem?>(null) }
    var sortMenu by remember { mutableStateOf(false) }

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbar.showSnackbar(resources.getString(changeFailedText(it))) }
    }

    moving?.let { item ->
        MoveDialog(
            current = item.playlist,
            others = state.otherPlaylists,
            onMove = { to -> viewModel.move(item, to); moving = null },
            onNew = { movingToNew = item; moving = null },
            onDismiss = { moving = null },
        )
    }
    movingToNew?.let { item ->
        PlaylistNameDialog(
            title = stringResource(R.string.action_new_playlist),
            confirm = stringResource(R.string.action_create),
            onConfirm = { viewModel.move(item, it); movingToNew = null },
            onDismiss = { movingToNew = null },
        )
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.download_delete_file_title)) },
            text = { Text(item.file.name) },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(item); deleting = null }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    val title = viewModel.name ?: stringResource(R.string.download_playlist_unsorted)
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(state.playlist?.name ?: title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(painterResource(R.drawable.ic_filter_list), contentDescription = stringResource(R.string.download_sort))
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            SortItem(R.string.download_sort_name, state.sort == PlaylistSort.NAME) {
                                sortMenu = false
                                viewModel.setSort(PlaylistSort.NAME)
                            }
                            SortItem(R.string.download_sort_newest, state.sort == PlaylistSort.NEWEST) {
                                sortMenu = false
                                viewModel.setSort(PlaylistSort.NEWEST)
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val playlist = state.playlist
            when {
                !state.loaded -> FullScreenLoading()
                playlist == null -> MessageState(stringResource(R.string.download_playlist_missing), Modifier.fillMaxSize())
                else -> PlaylistContent(
                    playlist = playlist,
                    busy = state.busy,
                    onPlay = viewModel::play,
                    onShuffle = viewModel::shuffle,
                    onMove = { moving = it },
                    onDelete = { deleting = it },
                )
            }
        }
    }
}

@Composable
private fun SortItem(text: Int, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(text)) },
        trailingIcon = if (selected) ({ Icon(painterResource(R.drawable.ic_check), null) }) else null,
        onClick = onClick,
    )
}

@Composable
private fun PlaylistContent(
    playlist: DownloadPlaylist,
    busy: Boolean,
    onPlay: (Int) -> Unit,
    onShuffle: () -> Unit,
    onMove: (DownloadItem) -> Unit,
    onDelete: (DownloadItem) -> Unit,
) {
    val context = LocalContext.current
    val count = pluralStringResource(R.plurals.download_file_count, playlist.items.size, playlist.items.size)
    val summary = stringResource(R.string.download_playlist_summary, count, Formatter.formatShortFileSize(context, playlist.totalBytes))
    val empty = stringResource(R.string.download_playlist_empty)
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "header") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onPlay(0) }, enabled = playlist.items.isNotEmpty()) {
                        Icon(painterResource(R.drawable.ic_play_arrow), null, Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.action_play_all))
                    }
                    FilledTonalButton(onClick = onShuffle, enabled = playlist.items.size > 1) {
                        Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.download_shuffle))
                    }
                }
            }
        }
        if (playlist.items.isEmpty()) item(key = "empty") { MessageState(empty, Modifier.padding(16.dp)) }
        itemsIndexed(playlist.items, key = { _, item -> item.file.documentId }) { index, item ->
            ItemRow(item, enabled = !busy, onClick = { onPlay(index) }, onMove = { onMove(item) }, onDelete = { onDelete(item) })
        }
    }
}

@Composable
private fun ItemRow(item: DownloadItem, enabled: Boolean, onClick: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(112.dp), contentAlignment = Alignment.Center) {
            VideoThumbnail(item.thumbnailUrl, Modifier.fillMaxWidth(), durationSec = item.durationMs?.div(1000))
            // A file of no known video: show what kind of file it is.
            if (item.thumbnailUrl == null) {
                Icon(
                    painterResource(if (item.isVideo) R.drawable.ic_video_library else R.drawable.ic_audio_file),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(item.channel, Formatter.formatShortFileSize(context, item.file.size)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.download_more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.download_move)) }, onClick = { menu = false; onMove() })
                DropdownMenuItem(text = { Text(stringResource(R.string.download_remove_delete_file)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

/** Where to move a file: another playlist, Unsorted, or a new playlist. */
@Composable
private fun MoveDialog(current: String?, others: List<String>, onMove: (String?) -> Unit, onNew: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.download_move_title)) },
        text = {
            LazyColumn {
                itemsIndexed(others, key = { _, name -> name }) { _, name ->
                    ListItem(
                        headlineContent = { Text(name) },
                        leadingContent = { Icon(painterResource(R.drawable.ic_folder), null) },
                        modifier = Modifier.clickable { onMove(name) },
                    )
                }
                if (current != null) {
                    item(key = "unsorted") {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.download_playlist_unsorted)) },
                            leadingContent = { Icon(painterResource(R.drawable.ic_folder), null) },
                            modifier = Modifier.clickable { onMove(null) },
                        )
                    }
                }
                item(key = "new") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.download_playlist_new)) },
                        leadingContent = { Icon(painterResource(R.drawable.ic_add), null) },
                        modifier = Modifier.clickable(onClick = onNew),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
