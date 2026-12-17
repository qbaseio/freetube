package io.qbase.freetube.ui.screen.video

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.data.repository.DownloadRepository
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
import io.qbase.freetube.download.AudioDownloadOption
import io.qbase.freetube.download.DownloadSpec
import io.qbase.freetube.download.VideoDownloadOption
import io.qbase.freetube.download.audioDownloadOptions
import io.qbase.freetube.download.defaultAudioOption
import io.qbase.freetube.download.defaultVideoOption
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.player.SleepTimer
import io.qbase.freetube.player.VideoCodecFamily
import kotlinx.coroutines.flow.first
import io.qbase.freetube.download.storage.DownloadFolder
import io.qbase.freetube.download.videoDownloadOptions
import io.qbase.freetube.player.PlayerConnection
import io.qbase.freetube.player.isPlayable
import io.qbase.freetube.ui.navigation.VideoRoute
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface VideoDetailUiState {
    data object Loading : VideoDetailUiState
    data class Error(val error: AppError) : VideoDetailUiState
    data class Loaded(
        val detail: VideoDetail,
        val playable: Boolean,
        val videoDownloads: List<VideoDownloadOption>,
        val audioDownloads: List<AudioDownloadOption>,
        /** The options the download defaults in Settings pick; shown first in the sheet. */
        val defaultVideoDownload: VideoDownloadOption? = null,
        val defaultAudioDownload: AudioDownloadOption? = null,
    ) : VideoDetailUiState
}

/** One-off events for the screen. */
sealed interface VideoDetailEvent {
    /** No usable download folder yet: explain, then open the folder picker. */
    data object NeedFolder : VideoDetailEvent
    data object DownloadQueued : VideoDetailEvent
    data object FolderUnusable : VideoDetailEvent
}

@HiltViewModel
class VideoDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: VideoRepository,
    private val playerConnection: PlayerConnection,
    private val downloads: DownloadRepository,
    private val folder: DownloadFolder,
    private val subscriptions: SubscriptionRepository,
    private val history: HistoryRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val videoId = savedStateHandle.toRoute<VideoRoute>().id

    private val _state = MutableStateFlow<VideoDetailUiState>(VideoDetailUiState.Loading)
    val state: StateFlow<VideoDetailUiState> = _state.asStateFlow()

    val controller: StateFlow<MediaController?> = playerConnection.controller
    val sleepTimer: StateFlow<SleepTimer> = playerConnection.sleepTimer
    val segments = playerConnection.segments

    fun setSleepTimer(minutes: Int) = playerConnection.setSleepTimer(minutes)

    private val _events = Channel<VideoDetailEvent>(Channel.BUFFERED)
    val events: Flow<VideoDetailEvent> = _events.receiveAsFlow()

    /** A download chosen before the folder was picked. */
    private var pendingDownload: Pair<DownloadSpec, Long?>? = null

    /** Opening a video page starts it once; coming back to the page later doesn't take over the player. */
    private var autoplayed = false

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
                    val streams = result.value.streams
                    val duration = result.value.summary.durationSec
                    val videoOptions = videoDownloadOptions(streams, duration)
                    val audioOptions = audioDownloadOptions(streams, duration)
                    val prefs = settings.settings.first()
                    VideoDetailUiState.Loaded(
                        result.value,
                        playable,
                        videoOptions,
                        audioOptions,
                        defaultVideoOption(
                            videoOptions,
                            prefs.downloadDefaultVideoHeight,
                            VideoCodecFamily.valueOf(prefs.downloadPreferredVideoCodec.name),
                        ),
                        defaultAudioOption(audioOptions, prefs.downloadDefaultAudioFormat),
                    )
                }
                is Outcome.Failure -> VideoDetailUiState.Error(result.error)
            }
        }
    }

    fun download(spec: DownloadSpec, estimatedBytes: Long?) {
        viewModelScope.launch {
            if (folder.isUsable()) {
                enqueue(spec, estimatedBytes)
            } else {
                pendingDownload = spec to estimatedBytes
                _events.send(VideoDetailEvent.NeedFolder)
            }
        }
    }

    fun onFolderPicked(tree: Uri) {
        viewModelScope.launch {
            folder.grant(tree)
            if (!folder.isUsable()) {
                _events.send(VideoDetailEvent.FolderUnusable)
                return@launch
            }
            downloads.retryFolderFailures()
            pendingDownload?.let { (spec, bytes) -> enqueue(spec, bytes) }
            pendingDownload = null
        }
    }

    private suspend fun enqueue(spec: DownloadSpec, estimatedBytes: Long?) {
        val loaded = _state.value as? VideoDetailUiState.Loaded ?: return
        downloads.enqueue(loaded.detail.summary, spec, estimatedBytes)
        _events.send(VideoDetailEvent.DownloadQueued)
    }

    fun play() {
        val video = (_state.value as? VideoDetailUiState.Loaded)?.detail?.summary ?: return
        viewModelScope.launch { playerConnection.play(video, history.resumePositionMs(video)) }
    }
}
