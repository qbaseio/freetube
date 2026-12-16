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
import io.qbase.freetube.download.storage.DownloadFolder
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

data class FolderState(val name: String?, val usable: Boolean)

data class DownloadsUiState(
    val downloads: List<DownloadEntity> = emptyList(),
    val folder: FolderState = FolderState(null, usable = true),
    val loaded: Boolean = false,
) {
    /** Show the "choose a folder" banner: the folder is unusable and something is waiting for it. */
    val folderProblem: Boolean
        get() = !folder.usable && downloads.any {
            it.errorKind == DownloadError.FOLDER_ACCESS_LOST || it.status.isActive
        }
}

sealed interface DownloadsEvent {
    data object FileMissing : DownloadsEvent
    data object FolderUnusable : DownloadsEvent
    /** Retrying needs a usable folder first: open the folder picker. */
    data object PickFolder : DownloadsEvent
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val folder: DownloadFolder,
    private val playerConnection: PlayerConnection,
) : ViewModel() {

    private val folderState = MutableStateFlow(FolderState(null, usable = true))

    val state: StateFlow<DownloadsUiState> = combine(repository.downloads, folderState) { downloads, folder ->
        DownloadsUiState(downloads, folder, loaded = true)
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
    }

    /** Re-checks the folder grant; call when the screen resumes (the user may have revoked it meanwhile). */
    fun refreshFolder() {
        viewModelScope.launch { folderState.value = FolderState(folder.displayName(), folder.isUsable()) }
    }

    fun onFolderPicked(tree: Uri) {
        viewModelScope.launch {
            folder.grant(tree)
            refreshFolder()
            if (folder.isUsable()) repository.retryFolderFailures() else _events.send(DownloadsEvent.FolderUnusable)
        }
    }

    fun pause(download: DownloadEntity) = launch { repository.pause(download.id) }
    fun resume(download: DownloadEntity) = launch {
        if (download.errorKind == DownloadError.FOLDER_ACCESS_LOST && !folder.isUsable()) {
            _events.send(DownloadsEvent.PickFolder)
        } else {
            repository.resume(download.id)
        }
    }
    fun cancel(download: DownloadEntity) = launch { repository.cancel(download.id) }
    fun remove(download: DownloadEntity, deleteFile: Boolean) = launch { repository.remove(download, deleteFile) }

    fun play(download: DownloadEntity) = launch {
        val uri = download.outputUri
        if (download.status != DownloadStatus.COMPLETED || uri == null) return@launch
        if (!repository.fileExists(download)) {
            _events.send(DownloadsEvent.FileMissing)
            return@launch
        }
        playerConnection.playFile(download.videoId, download.title, download.channel, download.thumbnailUrl, uri.toUri())
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
