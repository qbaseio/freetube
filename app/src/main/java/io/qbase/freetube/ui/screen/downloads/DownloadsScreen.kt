package io.qbase.freetube.ui.screen.downloads

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import io.qbase.freetube.download.storage.ChangeResult
import io.qbase.freetube.download.storage.DownloadPlaylist
import io.qbase.freetube.ui.library.PlaylistNameDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.R
import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.download.DownloadNotifications
import io.qbase.freetube.download.DownloadStatus
import io.qbase.freetube.ui.components.MessageState
import io.qbase.freetube.ui.components.VideoThumbnail
import io.qbase.freetube.ui.download.rememberFreeTubeFolderGrant

/**
 * The Downloads tab (DESIGN.md §6.8): downloads in progress, then the playlists of the download folder, then
 * files under an earlier folder. Tapping a playlist opens it through [onOpenPlaylist].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(onOpenPlaylist: (String?) -> Unit, viewModel: DownloadsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val folderGrant = rememberFreeTubeFolderGrant(viewModel::onFolderPicked)
    val snackbar = remember { SnackbarHostState() }
    var removing by remember { mutableStateOf<DownloadEntity?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<DownloadPlaylist?>(null) }
    var deleting by remember { mutableStateOf<DownloadPlaylist?>(null) }
    val listState = rememberLazyListState()
    // A new download lands at the top of "In progress"; bring it into view when the user was looking at the top.
    val newestId = state.inProgress.firstOrNull()?.id
    LaunchedEffect(newestId) {
        if (newestId != null && listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    val fileMissing = stringResource(R.string.download_file_missing)
    val folderFailed = stringResource(R.string.download_folder_failed)
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect {
            when (it) {
                DownloadsEvent.FileMissing -> snackbar.showSnackbar(fileMissing)
                DownloadsEvent.FolderUnusable -> snackbar.showSnackbar(folderFailed)
                is DownloadsEvent.NeedGrant -> folderGrant.request(it.folderExists)
                DownloadsEvent.WrongFolder -> folderGrant.refused()
                is DownloadsEvent.ChangeFailed -> snackbar.showSnackbar(resources.getString(changeFailedText(it.result)))
            }
        }
    }

    removing?.let { download ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.download_remove_title)) },
            text = { Text(download.outputName ?: download.title) },
            confirmButton = {
                TextButton(onClick = { viewModel.remove(download, deleteFile = true); removing = null }) {
                    Text(stringResource(R.string.download_remove_delete_file))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.remove(download, deleteFile = false); removing = null }) {
                    Text(stringResource(R.string.download_remove_keep_file))
                }
            },
        )
    }
    if (creating) {
        PlaylistNameDialog(
            title = stringResource(R.string.action_new_playlist),
            confirm = stringResource(R.string.action_create),
            onConfirm = { viewModel.createPlaylist(it); creating = false },
            onDismiss = { creating = false },
        )
    }
    renaming?.let { playlist ->
        PlaylistNameDialog(
            title = stringResource(R.string.playlist_rename_title),
            confirm = stringResource(R.string.action_rename),
            initial = playlist.name.orEmpty(),
            onConfirm = { viewModel.renamePlaylist(playlist, it); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.playlist_delete_title, playlist.name.orEmpty())) },
            text = {
                Text(
                    pluralStringResource(R.plurals.download_file_count, playlist.items.size, playlist.items.size) + ". " +
                        stringResource(R.string.download_playlist_delete_text),
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.deletePlaylist(playlist); deleting = null }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.nav_downloads))
                        Text(
                            if (state.folder.usable) {
                                stringResource(R.string.download_folder_current, stringResource(R.string.download_folder_path))
                            } else {
                                stringResource(R.string.download_folder_no_access)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { creating = true }, enabled = !state.busy) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.action_new_playlist))
                    }
                    // The folder is fixed (DESIGN.md §6.7): only access can be granted, when it's missing.
                    if (!state.folder.usable) {
                        TextButton(onClick = viewModel::requestGrant) { Text(stringResource(R.string.download_folder_grant)) }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.folderProblem) FolderBanner(onChoose = viewModel::requestGrant)
            PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = viewModel::refresh, modifier = Modifier.fillMaxSize()) {
                if (state.loaded && state.isEmpty) {
                    MessageState(stringResource(R.string.downloads_empty), Modifier.fillMaxSize())
                } else {
                    val inProgressTitle = stringResource(R.string.download_section_in_progress)
                    val playlistsTitle = stringResource(R.string.download_section_playlists)
                    val elsewhereTitle = stringResource(R.string.download_section_elsewhere)
                    LazyColumn(Modifier.fillMaxSize(), state = listState) {
                        if (state.inProgress.isNotEmpty()) {
                            item(key = "h-progress") { SectionTitle(inProgressTitle) }
                            items(state.inProgress, key = { "d-${it.id}" }) { download ->
                                DownloadRow(
                                    download = download,
                                    onPlay = {},
                                    onPause = { viewModel.pause(download) },
                                    onResume = { viewModel.resume(download) },
                                    onCancel = { viewModel.cancel(download) },
                                    onRemove = { removing = download },
                                )
                            }
                        }
                        if (state.playlists.isNotEmpty()) {
                            item(key = "h-playlists") { SectionTitle(playlistsTitle) }
                            items(state.playlists, key = { "p-${it.documentId}" }) { playlist ->
                                PlaylistRow(
                                    playlist = playlist,
                                    enabled = !state.busy,
                                    onOpen = { onOpenPlaylist(playlist.name) },
                                    onPlay = { viewModel.playPlaylist(playlist) },
                                    onRename = { renaming = playlist },
                                    onDelete = { deleting = playlist },
                                )
                            }
                        }
                        if (state.elsewhere.isNotEmpty()) {
                            item(key = "h-elsewhere") { SectionTitle(elsewhereTitle) }
                            items(state.elsewhere, key = { "e-${it.id}" }) { download ->
                                DownloadRow(
                                    download = download,
                                    onPlay = { viewModel.play(download) },
                                    onPause = {},
                                    onResume = {},
                                    onCancel = {},
                                    onRemove = { removing = download },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun PlaylistRow(
    playlist: DownloadPlaylist,
    enabled: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VideoThumbnail(playlist.cover, Modifier.width(112.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                playlist.name ?: stringResource(R.string.download_playlist_unsorted),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(
                    R.string.download_playlist_summary,
                    pluralStringResource(R.plurals.download_file_count, playlist.items.size, playlist.items.size),
                    Formatter.formatShortFileSize(context, playlist.totalBytes),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onPlay, enabled = playlist.items.isNotEmpty()) {
            Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = stringResource(R.string.action_play_all))
        }
        // Unsorted is the download folder itself: it can't be renamed or deleted.
        if (playlist.name != null) {
            Box {
                IconButton(onClick = { menu = true }, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.download_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_rename)) }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

/** What to tell the user when a playlist change didn't go through. */
internal fun changeFailedText(result: ChangeResult): Int = when (result) {
    ChangeResult.INVALID_NAME -> R.string.download_playlist_name_invalid
    ChangeResult.NAME_TAKEN -> R.string.download_playlist_name_taken
    ChangeResult.FOLDER_UNUSABLE -> R.string.download_folder_lost
    ChangeResult.HAS_DOWNLOADS -> R.string.download_playlist_has_downloads
    ChangeResult.DONE, ChangeResult.FAILED -> R.string.download_playlist_change_failed
}

@Composable
private fun FolderBanner(onChoose: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.download_folder_lost), color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onChoose, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.download_folder_grant))
            }
        }
    }
}

@Composable
private fun DownloadRow(
    download: DownloadEntity,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val status = download.status
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = status == DownloadStatus.COMPLETED, onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VideoThumbnail(download.thumbnailUrl, Modifier.width(112.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(download.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (status != DownloadStatus.COMPLETED) {
                Text(
                    stringResource(
                        R.string.download_playlist_target,
                        download.playlist ?: stringResource(R.string.download_playlist_unsorted),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                statusText(context, download),
                style = MaterialTheme.typography.bodySmall,
                color = if (status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            progressOf(download)?.let { fraction ->
                if (fraction < 0f) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                } else {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
        }
        when {
            status.isActive -> {
                IconButton(onClick = onPause) {
                    Icon(painterResource(R.drawable.ic_pause), contentDescription = stringResource(R.string.download_pause))
                }
                IconButton(onClick = onCancel) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.download_cancel))
                }
            }
            status == DownloadStatus.PAUSED -> {
                IconButton(onClick = onResume) {
                    Icon(painterResource(R.drawable.ic_download), contentDescription = stringResource(R.string.download_resume))
                }
                IconButton(onClick = onCancel) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.download_cancel))
                }
            }
            status == DownloadStatus.FAILED -> {
                IconButton(onClick = onResume) {
                    Icon(painterResource(R.drawable.ic_replay), contentDescription = stringResource(R.string.download_retry))
                }
                IconButton(onClick = onRemove) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.download_remove))
                }
            }
            else -> IconButton(onClick = onRemove) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.download_remove))
            }
        }
    }
}

/** 0..1 for a determinate bar, -1 for an indeterminate one, null for none. */
private fun progressOf(d: DownloadEntity): Float? = when (d.status) {
    DownloadStatus.QUEUED, DownloadStatus.WAITING_FOR_NETWORK, DownloadStatus.RESOLVING -> -1f
    DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED -> bytesFraction(d) ?: if (d.status == DownloadStatus.PAUSED) null else -1f
    DownloadStatus.PROCESSING -> d.processProgress.takeIf { it > 0f } ?: -1f
    else -> null
}

private fun bytesFraction(d: DownloadEntity): Float? {
    val total = (d.videoBytesTotal ?: 0) + (d.audioBytesTotal ?: 0)
    if (total <= 0) return null
    return ((d.videoBytesDone + d.audioBytesDone).toFloat() / total).coerceIn(0f, 1f)
}

private fun statusText(context: Context, d: DownloadEntity): String {
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val bytes = run {
        val total = (d.videoBytesTotal ?: 0) + (d.audioBytesTotal ?: 0)
        if (total > 0) context.getString(R.string.download_progress_bytes, size(d.videoBytesDone + d.audioBytesDone), size(total)) else null
    }
    val percent = bytesFraction(d)?.let { "${(it * 100).toInt()}%" }
    return when (d.status) {
        DownloadStatus.QUEUED -> context.getString(R.string.download_status_queued)
        DownloadStatus.WAITING_FOR_NETWORK -> context.getString(R.string.download_status_waiting)
        DownloadStatus.RESOLVING -> context.getString(R.string.download_status_resolving)
        DownloadStatus.DOWNLOADING -> listOfNotNull(context.getString(R.string.download_status_downloading), percent, bytes).joinToString(" · ")
        DownloadStatus.PROCESSING -> listOfNotNull(
            context.getString(R.string.download_status_processing),
            d.processProgress.takeIf { it > 0f }?.let { "${(it * 100).toInt()}%" },
        ).joinToString(" · ")
        DownloadStatus.PAUSED -> listOfNotNull(context.getString(R.string.download_status_paused), percent).joinToString(" · ")
        DownloadStatus.COMPLETED -> listOfNotNull(d.outputSize?.let(::size), d.outputName).joinToString(" · ")
        DownloadStatus.FAILED -> context.getString(
            R.string.download_status_failed,
            context.getString(d.errorKind?.let(DownloadNotifications::failureText) ?: R.string.download_error_network),
        )
        DownloadStatus.CANCELED -> ""
    }
}
