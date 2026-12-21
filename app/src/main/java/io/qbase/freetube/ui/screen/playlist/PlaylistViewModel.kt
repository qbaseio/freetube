package io.qbase.freetube.ui.screen.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.PlaylistDetail
import io.qbase.freetube.data.repository.BrowseRepository
import io.qbase.freetube.data.repository.LocalPlaylistRepository
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.player.PlaylistContext
import io.qbase.freetube.ui.navigation.PlaylistRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.download.DownloadChoices
import io.qbase.freetube.ui.download.DownloadSheetController
import io.qbase.freetube.ui.download.batchDownloadChoices
import kotlinx.coroutines.flow.update

/** The batch download sheet: [videos] in playlist order, and the one-for-all [choices]. */
data class BatchDownload(val videos: List<VideoSummary>, val choices: DownloadChoices)

sealed interface PlaylistUiState {
    data object Loading : PlaylistUiState
    data class Error(val error: AppError) : PlaylistUiState
    data class Loaded(val playlist: PlaylistDetail) : PlaylistUiState
}

/** One-off events for the screen. */
sealed interface PlaylistEvent {
    data class Saved(val name: String, val count: Int) : PlaylistEvent
    data class SaveFailed(val error: AppError) : PlaylistEvent
}

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: BrowseRepository,
    private val localPlaylists: LocalPlaylistRepository,
    private val playerConnection: PlayerConnection,
    private val settings: SettingsRepository,
    downloadSheetFactory: DownloadSheetController.Factory,
) : ViewModel() {

    private val url = savedStateHandle.toRoute<PlaylistRoute>().url

    private val _state = MutableStateFlow<PlaylistUiState>(PlaylistUiState.Loading)
    val state: StateFlow<PlaylistUiState> = _state.asStateFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val _events = Channel<PlaylistEvent>(Channel.BUFFERED)
    val events: Flow<PlaylistEvent> = _events.receiveAsFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val items: Flow<PagingData<ListItem>> = _state
        .filterIsInstance<PlaylistUiState.Loaded>()
        .flatMapLatest { repository.playlistItems(it.playlist) }
        .cachedIn(viewModelScope)

    /** The batch download sheet's state and actions (DESIGN.md §6.2). */
    val downloadSheet: DownloadSheetController = downloadSheetFactory.create(viewModelScope)

    private val _selection = MutableStateFlow(PlaylistSelection())

    /** Episodes picked for a batch download; empty while not selecting. */
    val selection: StateFlow<PlaylistSelection> = _selection.asStateFlow()

    private val _batch = MutableStateFlow<BatchDownload?>(null)

    /** The batch download sheet, open while non-null. */
    val batch: StateFlow<BatchDownload?> = _batch.asStateFlow()

    init {
        load()
    }

    fun toggleSelected(id: String) = _selection.update { it.toggle(id) }

    /** A long-press on [id]; [order] is the loaded list's video ids, top to bottom. */
    fun longPress(order: List<String>, id: String) = _selection.update { it.longPress(order, id) }

    fun clearSelection() {
        _selection.value = PlaylistSelection()
    }

    /** Opens the batch sheet for the selected episodes of [loaded], in playlist order. */
    fun openBatch(loaded: List<ListItem>) {
        val videos = _selection.value.inOrder(loaded.filterIsInstance<ListItem.Video>().map { it.video })
        if (videos.isEmpty()) return
        viewModelScope.launch { _batch.value = BatchDownload(videos, settings.batchDownloadChoices()) }
    }

    fun closeBatch() {
        _batch.value = null
    }

    fun load() {
        _state.value = PlaylistUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.playlist(url)) {
                is Outcome.Success -> PlaylistUiState.Loaded(result.value)
                is Outcome.Failure -> PlaylistUiState.Error(result.error)
            }
        }
    }

    /** Copies the whole playlist (every page) into a new local playlist of the same name. */
    fun saveToLibrary() {
        val playlist = (_state.value as? PlaylistUiState.Loaded)?.playlist ?: return
        if (_saving.value) return
        _saving.value = true
        viewModelScope.launch {
            try {
                _events.send(
                    when (val result = repository.allPlaylistVideos(playlist)) {
                        is Outcome.Success -> {
                            localPlaylists.createWith(playlist.name, result.value)
                            PlaylistEvent.Saved(playlist.name, result.value.size)
                        }
                        is Outcome.Failure -> PlaylistEvent.SaveFailed(result.error)
                    },
                )
            } finally {
                _saving.value = false
            }
        }
    }

    /**
     * Plays the playlist from [video] (the first one for Play all), queued as this playlist (DESIGN.md §7.4).
     * [items] are the videos loaded so far: YouTube pages long playlists, and the service appends the rest.
     */
    fun playFrom(items: List<ListItem>, video: VideoSummary?) {
        val playlist = (_state.value as? PlaylistUiState.Loaded)?.playlist ?: return
        val videos = items.filterIsInstance<ListItem.Video>().map { it.video }
        val start = video?.let { v -> videos.indexOfFirst { it.id == v.id } }?.coerceAtLeast(0) ?: 0
        playerConnection.playAll(
            videos,
            start,
            PlaylistContext(playlist.name, playlist.uploaderName, playlist.url, playlist.videoCount),
        )
    }
}
