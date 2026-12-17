package io.qbase.freetube.ui.screen.debug

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.data.repository.VideoRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ExtractorDebugUiState(
    val input: String = "",
    val loading: Boolean = false,
    val detail: VideoDetail? = null,
    val error: AppError? = null,
)

@HiltViewModel
class ExtractorDebugViewModel @Inject constructor(
    private val videoRepository: VideoRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ExtractorDebugUiState())
    val state: StateFlow<ExtractorDebugUiState> = _state.asStateFlow()

    private var resolveJob: Job? = null

    fun onInputChange(input: String) = _state.update { it.copy(input = input) }

    fun resolve() {
        val input = _state.value.input
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, detail = null) }
            when (val result = videoRepository.getVideoDetail(input, forceRefresh = true)) {
                is Outcome.Success -> _state.update { it.copy(loading = false, detail = result.value) }
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = result.error) }
            }
        }
    }
}
