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
import io.qbase.freetube.data.repository.HistoryRepository
import io.qbase.freetube.data.repository.SubscriptionRepository
import io.qbase.freetube.core.model.ChannelRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.player.SleepTimer
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.player.isPlayable
import io.qbase.freetube.ui.navigation.VideoRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.qbase.freetube.download.DownloadChoices
import io.qbase.freetube.ui.download.DownloadSheetController
import io.qbase.freetube.ui.download.downloadChoices

sealed interface VideoDetailUiState {
    data object Loading : VideoDetailUiState
    data class Error(val error: AppError) : VideoDetailUiState
    data class Loaded(
        val detail: VideoDetail,
        val playable: Boolean,
        /** What the download sheet offers (DESIGN.md §6.2). */
        val downloads: DownloadChoices,
    ) : VideoDetailUiState
}

@HiltViewModel
class VideoDetailViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: VideoRepository,
    private val playerConnection: PlayerConnection,
    downloadSheetFactory: DownloadSheetController.Factory,
    private val subscriptions: SubscriptionRepository,
    private val history: HistoryRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<VideoRoute>()
    val videoId = route.id

    /** Whether the page opens with the playlist panel shown. */
    val showPlaylistInitially = route.showPlaylist

    /** Whether the playlist panel slides in when it first shows (opened from a playlist page, not following it). */
    val slidePlaylistIn = route.slidePlaylistIn

    private val _state = MutableStateFlow<VideoDetailUiState>(VideoDetailUiState.Loading)
    val state: StateFlow<VideoDetailUiState> = _state.asStateFlow()

    val controller: StateFlow<MediaController?> = playerConnection.controller
    val sleepTimer: StateFlow<SleepTimer> = playerConnection.sleepTimer
    val segments = playerConnection.segments

    fun setSleepTimer(minutes: Int) = playerConnection.setSleepTimer(minutes)

    /** The "Autoplay related videos" setting, behind the player's autoplay switch (DESIGN.md §7.4). */
    val autoplay: StateFlow<Boolean> = settings.settings.map { it.autoplayRelated }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setAutoplay(on: Boolean) {
        viewModelScope.launch { settings.update { it.copy(autoplayRelated = on) } }
    }

    /** The caption language the user last chose; null for the device language (DESIGN.md §16). */
    val captionLanguage: StateFlow<String?> = settings.settings.map { it.captionLanguage }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Remembers captions on or off for the next videos and, when [language] isn't null, the language chosen. */
    fun setCaptionPreference(enabled: Boolean, language: String?) {
        viewModelScope.launch {
            settings.update { it.copy(captionsEnabled = enabled, captionLanguage = language ?: it.captionLanguage) }
        }
    }

    /** The download sheet's state and actions (DESIGN.md §6.2). */
    val downloadSheet: DownloadSheetController = downloadSheetFactory.create(viewModelScope)

    /**
     * Opening a video page starts it once; coming back to the page later doesn't take over the player. Saved, so a
     * page recreated after the process was killed doesn't start playing by itself either.
     */
    private var autoplayed: Boolean
        get() = savedStateHandle[KEY_AUTOPLAYED] ?: false
        set(value) = savedStateHandle.set(KEY_AUTOPLAYED, value)

    @OptIn(ExperimentalCoroutinesApi::class)
    val isSubscribed: StateFlow<Boolean> = _state
        .map { (it as? VideoDetailUiState.Loaded)?.detail?.summary?.channelUrl }
        .distinctUntilChanged()
        .flatMapLatest { url -> if (url == null) flowOf(false) else subscriptions.observeIsSubscribed(url) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        load()
    }

    fun toggleSubscription() {
        val detail = (_state.value as? VideoDetailUiState.Loaded)?.detail ?: return
        val url = detail.summary.channelUrl ?: return
        viewModelScope.launch {
            if (isSubscribed.value) {
                subscriptions.unsubscribe(url)
            } else {
                subscriptions.subscribe(ChannelRef(url, detail.summary.channelName, detail.channelAvatarUrl))
            }
        }
    }

    fun load() {
        _state.value = VideoDetailUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.getVideoDetail(videoId)) {
                is Outcome.Success -> {
                    val playable = result.value.isPlayable()
                    if (playable && !autoplayed) {
                        autoplayed = true
                        // Continue where the user stopped last time (DESIGN.md §5.4).
                        playerConnection.play(result.value.summary, history.resumePositionMs(result.value.summary))
                    }
                    VideoDetailUiState.Loaded(result.value, playable, settings.downloadChoices(result.value))
                }
                is Outcome.Failure -> VideoDetailUiState.Error(result.error)
            }
        }
    }

    fun play() {
        val video = (_state.value as? VideoDetailUiState.Loaded)?.detail?.summary ?: return
        viewModelScope.launch { playerConnection.play(video, history.resumePositionMs(video)) }
    }

    private companion object {
        const val KEY_AUTOPLAYED = "autoplayed"
    }
}
