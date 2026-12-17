package io.qbase.freetube.ui.screen.downloads

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.data.prefs.PlaylistSort
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.download.storage.ChangeResult
import io.qbase.freetube.download.storage.DownloadItem
import io.qbase.freetube.download.storage.DownloadLibrary
import io.qbase.freetube.download.storage.DownloadPlaylist
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.ui.navigation.DownloadPlaylistRoute
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DownloadPlaylistUiState(
    val loaded: Boolean = false,
    /** Null once loaded: the folder is gone (renamed or deleted elsewhere). */
    val playlist: DownloadPlaylist? = null,
    /** The other playlists a file can move to. */
    val otherPlaylists: List<String> = emptyList(),
    val sort: PlaylistSort = PlaylistSort.NAME,
    val busy: Boolean = false,
)

/** One download playlist (DESIGN.md §6.8): its files, Play all and Shuffle, moving and deleting files. */
@HiltViewModel
class DownloadPlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val library: DownloadLibrary,
    private val settings: SettingsRepository,
    private val playerConnection: PlayerConnection,
) : ViewModel() {
    /** The folder name; null for Unsorted. */
    val name: String? = savedStateHandle.toRoute<DownloadPlaylistRoute>().name

    val state: StateFlow<DownloadPlaylistUiState> = combine(library.state, settings.settings, library.busy) { lib, prefs, busy ->
        val playlist = lib.playlists.firstOrNull { matches(it) }
        DownloadPlaylistUiState(
            loaded = lib.loaded,
            playlist = playlist,
            otherPlaylists = lib.playlists.mapNotNull { it.name }.filterNot { playlist != null && it == playlist.name },
            sort = prefs.downloadPlaylistSort,
            busy = busy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadPlaylistUiState())

    private val _events = Channel<ChangeResult>(Channel.BUFFERED)
    /** Changes that didn't go through. */
    val events: Flow<ChangeResult> = _events.receiveAsFlow()

    private fun matches(p: DownloadPlaylist) = if (name == null) p.name == null else p.name.equals(name, ignoreCase = true)

    fun onResume() {
        viewModelScope.launch { library.refresh() }
    }

    /** Plays the playlist from [index]. */
    fun play(index: Int) {
        val items = state.value.playlist?.items ?: return
        playerConnection.playFiles(items.map { it.toLocalFile() }, startIndex = index)
    }

    fun shuffle() {
        val items = state.value.playlist?.items ?: return
        playerConnection.playFiles(items.map { it.toLocalFile() }, shuffle = true)
    }

    /** Moves [item] to the playlist [to]; null for Unsorted. A new name creates the playlist. */
    fun move(item: DownloadItem, to: String?) = change { library.move(item, to) }

    fun delete(item: DownloadItem) = change { library.delete(item) }

    fun setSort(sort: PlaylistSort) {
        viewModelScope.launch {
            settings.update { it.copy(downloadPlaylistSort = sort) }
            library.refresh()
        }
    }

    private fun change(block: suspend () -> ChangeResult) {
        viewModelScope.launch {
            val result = block()
            if (result != ChangeResult.DONE) _events.send(result)
        }
    }
}
