package io.qbase.freetube.ui.screen.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.repository.LocalPlaylistRepository
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.player.PlaylistContext
import io.qbase.freetube.ui.navigation.LocalPlaylistRoute
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface LocalPlaylistUiState {
    data object Loading : LocalPlaylistUiState
    /** The playlist was deleted (here or elsewhere). */
    data object Gone : LocalPlaylistUiState
    data class Loaded(val name: String, val videos: List<VideoSummary>) : LocalPlaylistUiState
}

@HiltViewModel
class LocalPlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: LocalPlaylistRepository,
    private val playerConnection: PlayerConnection,
) : ViewModel() {

    private val id = savedStateHandle.toRoute<LocalPlaylistRoute>().id

    val state: StateFlow<LocalPlaylistUiState> =
        combine(repository.observeName(id), repository.observeVideos(id)) { name, videos ->
            if (name == null) LocalPlaylistUiState.Gone else LocalPlaylistUiState.Loaded(name, videos)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocalPlaylistUiState.Loading)

    fun playAll(startIndex: Int = 0) {
        (state.value as? LocalPlaylistUiState.Loaded)?.let {
            playerConnection.playAll(it.videos, startIndex, PlaylistContext(it.name))
        }
    }

    fun rename(name: String) {
        viewModelScope.launch { repository.rename(id, name) }
    }

    fun delete() {
        viewModelScope.launch { repository.delete(id) }
    }

    fun remove(videoId: String) {
        viewModelScope.launch { repository.remove(id, videoId) }
    }
}
