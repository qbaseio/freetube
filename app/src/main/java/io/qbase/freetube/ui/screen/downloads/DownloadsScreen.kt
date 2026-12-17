package io.qbase.freetube.ui.screen.downloads

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.clickable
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
import io.qbase.freetube.ui.download.rememberFolderPicker

/** The Downloads tab: every download with its state and actions, plus the download folder (DESIGN.md §6.7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(viewModel: DownloadsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pickFolder = rememberFolderPicker(viewModel::onFolderPicked)
    val snackbar = remember { SnackbarHostState() }
    var removing by remember { mutableStateOf<DownloadEntity?>(null) }
    val listState = rememberLazyListState()
    // The list is newest first and keeps its anchor item in view, so a new download would land above the
    // visible area. Bring it into view when the user was looking at the top of the list.
    val newestId = state.downloads.firstOrNull()?.id
    LaunchedEffect(newestId) {
        if (newestId != null && listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }

    LifecycleResumeEffect(viewModel) {
        viewModel.refreshFolder()
        onPauseOrDispose { }
    }
    val fileMissing = stringResource(R.string.download_file_missing)
    val folderFailed = stringResource(R.string.download_folder_failed)
    LaunchedEffect(viewModel) {
        viewModel.events.collect {
            when (it) {
                DownloadsEvent.FileMissing -> snackbar.showSnackbar(fileMissing)
                DownloadsEvent.FolderUnusable -> snackbar.showSnackbar(folderFailed)
                DownloadsEvent.PickFolder -> pickFolder()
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.nav_downloads))
                        Text(
                            when (val name = state.folder.name) {
                                null -> stringResource(R.string.download_folder_unset)
                                else -> if (state.folder.usable) {
                                    stringResource(R.string.download_folder_current, name)
                                } else {
                                    stringResource(R.string.download_folder_unavailable, name)
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = pickFolder) {
                        Icon(painterResource(R.drawable.ic_folder), contentDescription = stringResource(R.string.download_folder_change))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.folderProblem) FolderBanner(onChoose = pickFolder)
            if (state.loaded && state.downloads.isEmpty()) {
                MessageState(stringResource(R.string.downloads_empty), Modifier.fillMaxSize())
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    items(state.downloads, key = { it.id }) { download ->
                        DownloadRow(
                            download = download,
                            onPlay = { viewModel.play(download) },
                            onPause = { viewModel.pause(download) },
                            onResume = { viewModel.resume(download) },
                            onCancel = { viewModel.cancel(download) },
                            onRemove = { removing = download },
                        )
                    }
                }
            }
        }
    }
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
                Text(stringResource(R.string.download_folder_choose))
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
