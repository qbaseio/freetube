package io.qbase.freetube.ui.screen.video

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.data.repository.VideoRepository
import io.qbase.freetube.ui.navigation.VideoRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface VideoDetailUiState {
    data object Loading : VideoDetailUiState
    data class Error(val error: AppError) : VideoDetailUiState
    data class Loaded(val detail: VideoDetail) : VideoDetailUiState
}

@HiltViewModel
class VideoDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: VideoRepository,
) : ViewModel() {

    private val videoId = savedStateHandle.toRoute<VideoRoute>().id

    private val _state = MutableStateFlow<VideoDetailUiState>(VideoDetailUiState.Loading)
    val state: StateFlow<VideoDetailUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = VideoDetailUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.getVideoDetail(videoId)) {
                is Outcome.Success -> VideoDetailUiState.Loaded(result.value)
                is Outcome.Failure -> VideoDetailUiState.Error(result.error)
            }
        }
    }
}
