package io.qbase.freetube.ui.screen.downloads

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.data.repository.DownloadRepository
import io.qbase.freetube.download.DownloadError
import io.qbase.freetube.download.DownloadStatus
import io.qbase.freetube.download.storage.ChangeResult
import io.qbase.freetube.download.storage.DownloadFolder
import io.qbase.freetube.download.storage.DownloadItem
import io.qbase.freetube.download.storage.DownloadLibrary
import io.qbase.freetube.download.storage.DownloadPlaylist
import io.qbase.freetube.player.LocalFile
import io.qbase.freetube.player.MediaItems
import io.qbase.freetube.player.PlayerConnection
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Whether the app can use `Download/FreeTube` (DESIGN.md §6.7). */
data class FolderState(val usable: Boolean)

data class DownloadsUiState(
    /** Unfinished downloads: queued, running, paused or failed. */
    val inProgress: List<DownloadEntity> = emptyList(),
    val playlists: List<DownloadPlaylist> = emptyList(),
    /** Finished downloads outside the current folder (DESIGN.md §6.8). */
    val elsewhere: List<DownloadEntity> = emptyList(),
    val folder: FolderState = FolderState(usable = true),
    val loaded: Boolean = false,
    /** A playlist change is running. */
    val busy: Boolean = false,
    /** A pull to refresh is running. */
    val refreshing: Boolean = false,
) {
    /** Show the "choose a folder" banner: the folder is unusable and something is waiting for it. */
    val folderProblem: Boolean
        get() = !folder.usable && inProgress.any {
            it.errorKind == DownloadError.FOLDER_ACCESS_LOST || it.status.isActive
        }

    val isEmpty: Boolean get() = inProgress.isEmpty() && playlists.isEmpty() && elsewhere.isEmpty()
}

sealed interface DownloadsEvent {
    data object FileMissing : DownloadsEvent
    data object FolderUnusable : DownloadsEvent
    /** Access to Download/FreeTube is needed: run the grant flow. [folderExists]: the app could create it. */
    data class NeedGrant(val folderExists: Boolean) : DownloadsEvent
    /** Another folder than Download/FreeTube was picked. */
    data object WrongFolder : DownloadsEvent
    /** A playlist change didn't go through. */
    data class ChangeFailed(val result: ChangeResult) : DownloadsEvent
}

/** The Downloads tab (DESIGN.md §6.8): downloads in progress, the playlists of the download folder, earlier files. */
@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val folder: DownloadFolder,
    private val library: DownloadLibrary,
    private val playerConnection: PlayerConnection,
) : ViewModel() {

    private val folderState = MutableStateFlow(FolderState(usable = true))
    private val refreshing = MutableStateFlow(false)

    val state: StateFlow<DownloadsUiState> = combine(
        repository.downloads,
        library.state,
        folderState,
        library.busy,
        refreshing,
    ) { downloads, lib, folder, busy, refreshing ->
        DownloadsUiState(
            // In queue order, as they start (DESIGN.md §6.5): a playlist batch reads in its YouTube order.
            inProgress = downloads.filter { it.status != DownloadStatus.COMPLETED }.sortedBy { it.id },
            playlists = lib.playlists,
            elsewhere = lib.elsewhere,
            folder = folder,
            loaded = lib.loaded,
            busy = busy,
            refreshing = refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsUiState())

    private val _events = Channel<DownloadsEvent>(Channel.BUFFERED)
    val events: Flow<DownloadsEvent> = _events.receiveAsFlow()

    init {
        // A download that just failed on the folder means the grant went away while the screen is open.
        repository.downloads
            .map { list -> list.count { it.errorKind == DownloadError.FOLDER_ACCESS_LOST } }
            .distinctUntilChanged()
            .onEach { refreshFolder() }
            .launchIn(viewModelScope)
        // A finished download lands in its playlist: rescan when the set of finished downloads changes.
        repository.downloads
            .map { list -> list.filter { it.status == DownloadStatus.COMPLETED }.map { it.id }.toSet() }
            .distinctUntilChanged()
            .onEach { library.refresh() }
            .launchIn(viewModelScope)
    }

    /** Re-checks the folder grant and rescans; call when the screen resumes (the folder may have changed meanwhile). */
    fun onResume() {
        refreshFolder()
        viewModelScope.launch { library.refresh() }
    }

    /** Pull to refresh. */
    fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            try {
                refreshFolderNow()
                library.refresh()
            } finally {
                refreshing.value = false
            }
        }
    }

    private fun refreshFolder() {
        viewModelScope.launch { refreshFolderNow() }
    }

    private suspend fun refreshFolderNow() {
        folderState.value = FolderState(folder.isUsable())
    }

    /** Grant access to Download/FreeTube: creates it if needed, then the screen explains and opens the picker. */
    fun requestGrant() = launch { _events.send(DownloadsEvent.NeedGrant(folder.prepare())) }

    fun onFolderPicked(tree: Uri) {
        viewModelScope.launch {
            if (!folder.grant(tree)) {
                _events.send(DownloadsEvent.WrongFolder)
                return@launch
            }
            refreshFolderNow()
            library.refresh()
            if (folder.isUsable()) repository.retryFolderFailures() else _events.send(DownloadsEvent.FolderUnusable)
        }
    }

    fun createPlaylist(name: String) = change { if (folder.isUsable()) library.createPlaylist(name) else needGrant() }
    fun renamePlaylist(playlist: DownloadPlaylist, name: String) = change { library.renamePlaylist(playlist, name) }
    fun deletePlaylist(playlist: DownloadPlaylist) = change { library.deletePlaylist(playlist) }

    fun playPlaylist(playlist: DownloadPlaylist, shuffle: Boolean = false) =
        playerConnection.playFiles(playlist.items.map { it.toLocalFile() }, shuffle = shuffle)

    fun pause(download: DownloadEntity) = launch { repository.pause(download.id) }
    fun resume(download: DownloadEntity) = launch {
        if (download.errorKind == DownloadError.FOLDER_ACCESS_LOST && !folder.isUsable()) {
            _events.send(DownloadsEvent.NeedGrant(folder.prepare()))
        } else {
            repository.resume(download.id)
        }
    }
    fun cancel(download: DownloadEntity) = launch { repository.cancel(download.id) }
    fun remove(download: DownloadEntity, deleteFile: Boolean) = launch {
        repository.remove(download, deleteFile)
        library.refresh()
    }

    /** Plays a finished download outside the playlists (an earlier folder). */
    fun play(download: DownloadEntity) = launch {
        val uri = download.outputUri
        if (download.status != DownloadStatus.COMPLETED || uri == null) return@launch
        if (!repository.fileExists(download)) {
            _events.send(DownloadsEvent.FileMissing)
            return@launch
        }
        playerConnection.playFile(download.videoId, download.title, download.channel, download.thumbnailUrl, uri.toUri())
    }

    private suspend fun needGrant(): ChangeResult {
        _events.send(DownloadsEvent.NeedGrant(folder.prepare()))
        return ChangeResult.DONE
    }

    private fun change(block: suspend () -> ChangeResult) = launch {
        val result = block()
        if (result != ChangeResult.DONE) _events.send(DownloadsEvent.ChangeFailed(result))
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

/** A playlist file as the player takes it: the video id as media id when the name has one (DESIGN.md §6.8). */
fun DownloadItem.toLocalFile() = LocalFile(
    mediaId = videoId ?: MediaItems.fileMediaId(file.documentId),
    title = title,
    artist = channel,
    artworkUri = thumbnailUrl,
    durationMs = durationMs,
    uri = file.uri.toUri(),
)
