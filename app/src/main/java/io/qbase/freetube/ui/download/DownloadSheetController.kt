package io.qbase.freetube.ui.download

import android.net.Uri
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.repository.DownloadRepository
import io.qbase.freetube.download.DownloadChoices
import io.qbase.freetube.download.DownloadSpec
import io.qbase.freetube.download.downloadChoices
import io.qbase.freetube.download.defaultDownloadCaption
import io.qbase.freetube.download.storage.DownloadFolder
import io.qbase.freetube.download.storage.DownloadLibrary
import io.qbase.freetube.download.storage.alreadyInPlaylist
import io.qbase.freetube.download.storage.defaultSaveTo
import io.qbase.freetube.download.storage.saveToChoices
import io.qbase.freetube.player.VideoCodecFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/** One-off events of the download flow, for the screen hosting the sheet. */
sealed interface DownloadSheetEvent {
    /** No access to Download/FreeTube yet: run the grant flow. [folderExists]: the app could create it. */
    data class NeedFolder(val folderExists: Boolean) : DownloadSheetEvent
    /** Another folder than Download/FreeTube was picked. */
    data object WrongFolder : DownloadSheetEvent
    data object DownloadQueued : DownloadSheetEvent
    data object FolderUnusable : DownloadSheetEvent
}

/**
 * The state and actions behind the download sheet (DESIGN.md §6.2, §6.8), shared by the video page and the ⋮ menu:
 * the **Save to** playlist, the caption to embed, the first-download folder grant and the enqueue.
 * Lives in a ViewModel's [scope]; create it with [Factory].
 */
class DownloadSheetController private constructor(
    private val scope: CoroutineScope,
    private val downloads: DownloadRepository,
    private val folder: DownloadFolder,
    private val library: DownloadLibrary,
    private val settings: SettingsRepository,
) {
    class Factory @Inject constructor(
        private val downloads: DownloadRepository,
        private val folder: DownloadFolder,
        private val library: DownloadLibrary,
        private val settings: SettingsRepository,
    ) {
        fun create(scope: CoroutineScope) = DownloadSheetController(scope, downloads, folder, library, settings)
    }

    private val _events = Channel<DownloadSheetEvent>(Channel.BUFFERED)
    val events: Flow<DownloadSheetEvent> = _events.receiveAsFlow()

    /** The video the sheet is open for. */
    private val video = MutableStateFlow<VideoSummary?>(null)

    /** The playlist chosen in the sheet; null until one is chosen, and none means no download (DESIGN.md §6.8). */
    private val savePlaylist = MutableStateFlow<String?>(null)

    /** The sheet's **Save to** row. */
    val saveTarget: StateFlow<SaveTarget> =
        combine(library.state, downloads.downloads, savePlaylist, video) { lib, rows, selected, video ->
            SaveTarget(
                playlists = saveToChoices(lib.playlists, rows),
                selected = selected,
                alreadyThere = video != null && alreadyInPlaylist(lib.playlists, selected, video.id),
            )
        }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), SaveTarget())

    private val _caption = MutableStateFlow<CaptionTrack?>(null)

    /** The caption track to embed, preselected when the sheet opens (DESIGN.md §16.4). */
    val caption: StateFlow<CaptionTrack?> = _caption.asStateFlow()

    /** A download chosen before access to the folder was granted. */
    private var pendingDownload: PendingDownload? = null

    private data class PendingDownload(
        val video: VideoSummary,
        val spec: DownloadSpec,
        val estimatedBytes: Long?,
        val playlist: String,
    )

    /** The sheet opened for [video]: rescan the playlists and preselect the one used last. */
    fun onSheetOpened(video: VideoSummary) {
        this.video.value = video
        _caption.value = null
        scope.launch {
            val prefs = settings.settings.first()
            library.refresh()
            val choices = saveToChoices(library.state.value.playlists, downloads.downloads.first())
            savePlaylist.value = defaultSaveTo(prefs.downloadLastPlaylist, choices)
        }
    }

    /** The video's [captions] are known: preselect what the player would show (DESIGN.md §16.4). */
    fun onCaptionsKnown(captions: List<CaptionTrack>) {
        scope.launch {
            val prefs = settings.settings.first()
            _caption.value =
                defaultDownloadCaption(captions, prefs.captionsEnabled, prefs.captionLanguage, Locale.getDefault().toLanguageTag())
        }
    }

    fun selectCaption(track: CaptionTrack?) {
        _caption.value = track
    }

    fun selectSavePlaylist(name: String) {
        savePlaylist.value = name
    }

    /** Downloads [video] into the chosen playlist; the sheet offers no option until one is chosen. */
    fun download(video: VideoSummary, spec: DownloadSpec, estimatedBytes: Long?) {
        val playlist = savePlaylist.value ?: return
        scope.launch {
            val pending = PendingDownload(video, spec, estimatedBytes, playlist)
            if (folder.isUsable()) {
                enqueue(pending)
            } else {
                pendingDownload = pending
                _events.send(DownloadSheetEvent.NeedFolder(folder.prepare()))
            }
        }
    }

    fun onFolderPicked(tree: Uri) {
        scope.launch {
            if (!folder.grant(tree)) {
                _events.send(DownloadSheetEvent.WrongFolder)
                return@launch
            }
            if (!folder.isUsable()) {
                _events.send(DownloadSheetEvent.FolderUnusable)
                return@launch
            }
            downloads.retryFolderFailures()
            pendingDownload?.let { enqueue(it) }
            pendingDownload = null
        }
    }

    private suspend fun enqueue(download: PendingDownload) {
        downloads.enqueue(download.video, download.spec, download.estimatedBytes, download.playlist)
        settings.update { it.copy(downloadLastPlaylist = download.playlist) }
        _events.send(DownloadSheetEvent.DownloadQueued)
    }
}

/** The download sheet's choices for [detail], with the download defaults from Settings. */
suspend fun SettingsRepository.downloadChoices(detail: VideoDetail): DownloadChoices {
    val prefs = settings.first()
    return downloadChoices(
        detail.streams,
        detail.summary.durationSec,
        prefs.downloadDefaultVideoHeight,
        VideoCodecFamily.valueOf(prefs.downloadPreferredVideoCodec.name),
        prefs.downloadDefaultAudioFormat,
    )
}
