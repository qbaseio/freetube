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
import io.qbase.freetube.download.storage.DownloadLibrary
import io.qbase.freetube.download.storage.alreadyInPlaylist
import io.qbase.freetube.download.storage.defaultSaveTo
import io.qbase.freetube.download.storage.saveToChoices
import io.qbase.freetube.ui.download.SaveTarget
import kotlinx.coroutines.flow.combine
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
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.download.defaultDownloadCaption
import java.util.Locale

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
    /** No access to Download/FreeTube yet: run the grant flow. [folderExists]: the app could create it. */
    data class NeedFolder(val folderExists: Boolean) : VideoDetailEvent
    /** Another folder than Download/FreeTube was picked. */
    data object WrongFolder : VideoDetailEvent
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
    private val library: DownloadLibrary,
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

    private val _events = Channel<VideoDetailEvent>(Channel.BUFFERED)
    val events: Flow<VideoDetailEvent> = _events.receiveAsFlow()

    /** A download chosen before access to the folder was granted. */
    private var pendingDownload: PendingDownload? = null

    private data class PendingDownload(val spec: DownloadSpec, val estimatedBytes: Long?, val playlist: String)

    /** The playlist chosen in the download sheet; null until one is chosen, and none means no download (DESIGN.md §6.8). */
    private val savePlaylist = MutableStateFlow<String?>(null)

    /** The download sheet's **Save to** row. */
    val saveTarget: StateFlow<SaveTarget> = combine(library.state, downloads.downloads, savePlaylist) { lib, rows, selected ->
        SaveTarget(
            playlists = saveToChoices(lib.playlists, rows),
            selected = selected,
            alreadyThere = alreadyInPlaylist(lib.playlists, selected, videoId),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SaveTarget())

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

    /** The download sheet opened: rescan the playlists and preselect the one used last. */
    fun onDownloadSheetOpened() {
        viewModelScope.launch {
            val prefs = settings.settings.first()
            // Before the rescan, which can take a moment: the row shouldn't change under the user's finger.
            downloadCaption.value = (_state.value as? VideoDetailUiState.Loaded)?.detail?.streams?.captions?.let {
                defaultDownloadCaption(it, prefs.captionsEnabled, prefs.captionLanguage, Locale.getDefault().toLanguageTag())
            }
            library.refresh()
            val choices = saveToChoices(library.state.value.playlists, downloads.downloads.first())
            savePlaylist.value = defaultSaveTo(prefs.downloadLastPlaylist, choices)
        }
    }

    /** The download sheet's preselected caption track, set when the sheet opens (DESIGN.md §16.4). */
    val downloadCaption = MutableStateFlow<CaptionTrack?>(null)

    fun selectDownloadCaption(track: CaptionTrack?) {
        downloadCaption.value = track
    }

    fun selectSavePlaylist(name: String) {
        savePlaylist.value = name
    }

    /** Downloads into the chosen playlist; the sheet offers no option until one is chosen. */
    fun download(spec: DownloadSpec, estimatedBytes: Long?) {
        val playlist = savePlaylist.value ?: return
        viewModelScope.launch {
            val pending = PendingDownload(spec, estimatedBytes, playlist)
            if (folder.isUsable()) {
                enqueue(pending)
            } else {
                pendingDownload = pending
                _events.send(VideoDetailEvent.NeedFolder(folder.prepare()))
            }
        }
    }

    fun onFolderPicked(tree: Uri) {
        viewModelScope.launch {
            if (!folder.grant(tree)) {
                _events.send(VideoDetailEvent.WrongFolder)
                return@launch
            }
            if (!folder.isUsable()) {
                _events.send(VideoDetailEvent.FolderUnusable)
                return@launch
            }
            downloads.retryFolderFailures()
            pendingDownload?.let { enqueue(it) }
            pendingDownload = null
        }
    }

    private suspend fun enqueue(download: PendingDownload) {
        val loaded = _state.value as? VideoDetailUiState.Loaded ?: return
        val (spec, estimatedBytes, playlist) = download
        downloads.enqueue(loaded.detail.summary, spec, estimatedBytes, playlist)
        settings.update { it.copy(downloadLastPlaylist = playlist) }
        _events.send(VideoDetailEvent.DownloadQueued)
    }

    fun play() {
        val video = (_state.value as? VideoDetailUiState.Loaded)?.detail?.summary ?: return
        viewModelScope.launch { playerConnection.play(video, history.resumePositionMs(video)) }
    }
}
