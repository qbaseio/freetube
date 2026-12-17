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
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.ui.navigation.PlaylistRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface PlaylistUiState {
    data object Loading : PlaylistUiState
    data class Error(val error: AppError) : PlaylistUiState
    data class Loaded(val playlist: PlaylistDetail) : PlaylistUiState
}

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: BrowseRepository,
    private val playerConnection: PlayerConnection,
) : ViewModel() {

    private val url = savedStateHandle.toRoute<PlaylistRoute>().url

    private val _state = MutableStateFlow<PlaylistUiState>(PlaylistUiState.Loading)
    val state: StateFlow<PlaylistUiState> = _state.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val items: Flow<PagingData<ListItem>> = _state
        .filterIsInstance<PlaylistUiState.Loaded>()
        .flatMapLatest { repository.playlistItems(it.playlist) }
        .cachedIn(viewModelScope)

    init {
        load()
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

    /** Plays the videos loaded so far (YouTube pages long playlists); the queue resolves each when it plays. */
    fun playAll(items: List<ListItem>) {
        playerConnection.playAll(items.filterIsInstance<ListItem.Video>().map { it.video })
    }
}
