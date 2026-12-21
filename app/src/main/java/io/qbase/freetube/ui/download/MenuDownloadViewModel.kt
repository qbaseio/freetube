package io.qbase.freetube.ui.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.repository.VideoRepository
import io.qbase.freetube.download.DownloadChoices
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The download sheet opened from a video's ⋮ menu (DESIGN.md §5.4): null while closed. */
data class MenuDownload(
    /** The menu's video, then the loaded one (fresher title and duration for the download row). */
    val video: VideoSummary,
    /** Null while the streams load. */
    val choices: DownloadChoices? = null,
    val error: AppError? = null,
)

/**
 * Download from a ⋮ menu: the menu only knows a [VideoSummary], so this loads the video's streams for the sheet's
 * options. Scoped to the activity, hosted by the nav host.
 */
@HiltViewModel
class MenuDownloadViewModel @Inject constructor(
    private val repository: VideoRepository,
    private val settings: SettingsRepository,
    downloadSheetFactory: DownloadSheetController.Factory,
) : ViewModel() {

    val downloadSheet: DownloadSheetController = downloadSheetFactory.create(viewModelScope)

    private val _state = MutableStateFlow<MenuDownload?>(null)
    val state: StateFlow<MenuDownload?> = _state.asStateFlow()

    private var loading: Job? = null

    fun open(video: VideoSummary) {
        _state.value = MenuDownload(video)
        load(video)
    }

    fun retry() {
        _state.value?.let { open(it.video) }
    }

    fun close() {
        loading?.cancel()
        _state.value = null
    }

    private fun load(video: VideoSummary) {
        loading?.cancel()
        loading = viewModelScope.launch {
            _state.value = when (val result = repository.getVideoDetail(video.id)) {
                is Outcome.Success -> MenuDownload(result.value.summary, settings.downloadChoices(result.value))
                is Outcome.Failure -> MenuDownload(video, error = result.error)
            }
        }
    }
}
