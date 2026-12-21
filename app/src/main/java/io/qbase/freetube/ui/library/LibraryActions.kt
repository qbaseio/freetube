package io.qbase.freetube.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.R
import io.qbase.freetube.core.model.LocalPlaylist
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.repository.LocalPlaylistRepository
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.ui.components.VideoThumbnail
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Feedback for the snackbar after a library action. */
sealed interface LibraryActionEvent {
    data object QueuedNext : LibraryActionEvent
    data object QueuedLast : LibraryActionEvent
    data class Saved(val playlistName: String) : LibraryActionEvent
}

/**
 * The video actions available from every list (⋮ menu) and the video page: queue and save to a local playlist.
 * Download, also in the menu, is [io.qbase.freetube.ui.download.MenuDownloadViewModel].
 * Scoped to the activity, hosted by the nav host.
 */
@HiltViewModel
class LibraryActionsViewModel @Inject constructor(
    private val playerConnection: PlayerConnection,
    private val playlists: LocalPlaylistRepository,
) : ViewModel() {

    val allPlaylists: StateFlow<List<LocalPlaylist>> =
        playlists.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _events = Channel<LibraryActionEvent>(Channel.BUFFERED)
    val events: Flow<LibraryActionEvent> = _events.receiveAsFlow()

    fun containing(videoId: String): Flow<Set<Long>> = playlists.observeContaining(videoId)

    fun playNext(video: VideoSummary) {
        playerConnection.playNext(video)
        _events.trySend(LibraryActionEvent.QueuedNext)
    }

    fun addToQueue(video: VideoSummary) {
        playerConnection.addToQueue(video)
        _events.trySend(LibraryActionEvent.QueuedLast)
    }

    fun setInPlaylist(playlist: LocalPlaylist, video: VideoSummary, inPlaylist: Boolean) {
        viewModelScope.launch {
            if (inPlaylist) {
                playlists.add(playlist.id, video)
                _events.send(LibraryActionEvent.Saved(playlist.name))
            } else {
                playlists.remove(playlist.id, video.id)
            }
        }
    }

    fun createAndAdd(name: String, video: VideoSummary) {
        viewModelScope.launch {
            val id = playlists.create(name)
            playlists.add(id, video)
            _events.send(LibraryActionEvent.Saved(name.trim()))
        }
    }
}

/** The ⋮ menu of a video. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoActionsSheet(
    video: VideoSummary,
    onDownload: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VideoThumbnail(video.thumbnailUrl, Modifier.width(96.dp))
            Column(Modifier.weight(1f)) {
                Text(video.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    video.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        HorizontalDivider()
        SheetAction(R.drawable.ic_download, R.string.action_download, onDownload)
        SheetAction(R.drawable.ic_queue_play_next, R.string.action_play_next, onPlayNext)
        SheetAction(R.drawable.ic_add_to_queue, R.string.action_add_to_queue, onAddToQueue)
        SheetAction(R.drawable.ic_playlist_add, R.string.action_save_to_playlist, onSave)
    }
}

@Composable
private fun SheetAction(icon: Int, label: Int, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Checklist of local playlists; ticking one adds the video, unticking removes it. */
@Composable
fun SaveToPlaylistDialog(
    playlists: List<LocalPlaylist>,
    containing: Set<Long>,
    onToggle: (LocalPlaylist, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        PlaylistNameDialog(
            title = stringResource(R.string.action_new_playlist),
            confirm = stringResource(R.string.action_create),
            onConfirm = {
                creating = false
                onCreate(it)
                onDismiss()
            },
            onDismiss = { creating = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_save_to_playlist)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(playlists, key = { it.id }) { playlist ->
                    val checked = playlist.id in containing
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onToggle(playlist, !checked) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { onToggle(playlist, it) })
                        Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                item(key = "new") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.action_new_playlist)) },
                        leadingContent = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                        modifier = Modifier.clickable { creating = true },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } },
    )
}

/** Asks for a playlist name (new playlist or rename). */
@Composable
fun PlaylistNameDialog(
    title: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    initial: String = "",
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_NAME_LENGTH) },
                label = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The save dialog for [video], wired to [viewModel]; [onClose] clears the request. */
@Composable
fun SaveToPlaylistHost(video: VideoSummary, viewModel: LibraryActionsViewModel, onClose: () -> Unit) {
    val playlists by viewModel.allPlaylists.collectAsStateWithLifecycle()
    val containingFlow = remember(video.id) { viewModel.containing(video.id) }
    val containing by containingFlow.collectAsStateWithLifecycle(emptySet())
    SaveToPlaylistDialog(
        playlists = playlists,
        containing = containing,
        onToggle = { playlist, add -> viewModel.setInPlaylist(playlist, video, add) },
        onCreate = { viewModel.createAndAdd(it, video) },
        onDismiss = onClose,
    )
}

private const val MAX_NAME_LENGTH = 100
