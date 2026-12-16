package io.qbase.freetube.ui.screen.video

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.data.repository.VideoRepository
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.player.isPlayable
import io.qbase.freetube.ui.navigation.VideoRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface VideoDetailUiState {
    data object Loading : VideoDetailUiState
    data class Error(val error: AppError) : VideoDetailUiState
    data class Loaded(val detail: VideoDetail, val playable: Boolean) : VideoDetailUiState
}

@HiltViewModel
class VideoDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: VideoRepository,
    private val playerConnection: PlayerConnection,
) : ViewModel() {

    private val videoId = savedStateHandle.toRoute<VideoRoute>().id

    private val _state = MutableStateFlow<VideoDetailUiState>(VideoDetailUiState.Loading)
    val state: StateFlow<VideoDetailUiState> = _state.asStateFlow()

    val controller: StateFlow<MediaController?> = playerConnection.controller

    /** Opening a video page starts it once; coming back to the page later doesn't take over the player. */
    private var autoplayed = false

    init {
        load()
    }

    fun load() {
        _state.value = VideoDetailUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.getVideoDetail(videoId)) {
                is Outcome.Success -> {
                    val playable = result.value.isPlayable()
                    if (playable && !autoplayed) {
                        autoplayed = true
                        playerConnection.play(result.value.summary)
                    }
                    VideoDetailUiState.Loaded(result.value, playable)
                }
                is Outcome.Failure -> VideoDetailUiState.Error(result.error)
            }
        }
    }

    fun play() {
        (_state.value as? VideoDetailUiState.Loaded)?.let { playerConnection.play(it.detail.summary) }
    }
}
