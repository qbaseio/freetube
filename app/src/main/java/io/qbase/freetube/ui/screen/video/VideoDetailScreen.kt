package io.qbase.freetube.ui.screen.video

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.qbase.freetube.R
import io.qbase.freetube.ui.download.DownloadSheet
import io.qbase.freetube.ui.download.rememberFreeTubeFolderGrant
import io.qbase.freetube.ui.download.rememberNotificationPermissionRequest
import io.qbase.freetube.ui.player.VideoPlayer
import io.qbase.freetube.ui.player.rememberPlayerObservation
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.ui.components.Avatar
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.ExpandableRichText
import io.qbase.freetube.ui.components.ErrorState
import io.qbase.freetube.ui.components.FullScreenError
import io.qbase.freetube.ui.components.LoadingState
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Chapter
import androidx.media3.common.MediaMetadata
import androidx.compose.foundation.verticalScroll
import io.qbase.freetube.ui.components.FullScreenLoading
import io.qbase.freetube.ui.components.SubscribeButton
import io.qbase.freetube.ui.components.VideoRow
import io.qbase.freetube.player.SleepTimer
import io.qbase.freetube.core.model.PlannedSegment
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.core.graphics.toRect
import io.qbase.freetube.ui.player.PipEffect
import io.qbase.freetube.ui.player.PlaylistCard
import io.qbase.freetube.ui.player.PlaylistPanel
import io.qbase.freetube.ui.player.rememberPlaylistState
import io.qbase.freetube.ui.player.QueueSheet
import io.qbase.freetube.ui.player.rememberIsInPip
import io.qbase.freetube.ui.player.rememberQueueState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import io.qbase.freetube.ui.components.VideoThumbnail
import io.qbase.freetube.player.MediaItems
import androidx.compose.ui.zIndex
import androidx.compose.foundation.shape.CircleShape
import io.qbase.freetube.ui.components.videoStatsLine
import io.qbase.freetube.ui.format.compactCount
import io.qbase.freetube.ui.format.formatDuration
import io.qbase.freetube.ui.format.pluralQuantity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoDetailScreen(
    actions: BrowseActions,
    onBack: () -> Unit,
    viewModel: VideoDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val controller by viewModel.controller.collectAsStateWithLifecycle()
    val subscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()
    val loaded = state as? VideoDetailUiState.Loaded
    val playingHere = controller?.let { rememberPlayerObservation(it).mediaId } == loaded?.detail?.summary?.id &&
        loaded != null
    // By the route's id, not the loaded detail: a page that follows a playlist stays full screen while it loads.
    val fullscreen = rememberFullscreen(
        enabled = playingHere || controller?.let { rememberPlayerObservation(it).mediaId } == viewModel.videoId,
    )
    val currentId = controller?.let { rememberPlayerObservation(it).mediaId }
    // The details failed to load (offline, for one) while this video plays, typically a downloaded file: the page
    // still shows the player, and keeps it through a retry.
    var detailsFailed by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        when (state) {
            is VideoDetailUiState.Error -> detailsFailed = true
            is VideoDetailUiState.Loaded -> detailsFailed = false
            VideoDetailUiState.Loading -> Unit
        }
    }
    val playingWithoutDetails = loaded == null && currentId == viewModel.videoId &&
        (state is VideoDetailUiState.Error || detailsFailed)
    val sleepTimer by viewModel.sleepTimer.collectAsStateWithLifecycle()
    val (segmentsFor, allSegments) = viewModel.segments.collectAsStateWithLifecycle().value
    // Only this video's segments (the extras may still describe the previous item for a moment).
    val shownId = if (playingWithoutDetails) viewModel.videoId else loaded?.detail?.summary?.id?.takeIf { playingHere }
    val segments = if (shownId != null && segmentsFor == shownId) allSegments else emptyList()
    val inPip = rememberIsInPip()
    val autoplay by viewModel.autoplay.collectAsStateWithLifecycle()
    val captionLanguage by viewModel.captionLanguage.collectAsStateWithLifecycle()
    val chapters = loaded?.detail?.chapters.orEmpty()
    // Previous / next open the page of the video they skip to, as in YouTube; plain auto-advances don't, unless
    // the queue is a playlist: then the page follows it, in place (DESIGN.md §7.4).
    var followQueue by remember { mutableStateOf(false) }
    val playlistState = controller?.let { rememberPlaylistState(it) }
    val inPlaylist = playingHere && playlistState?.playlist != null
    var playlistExpanded by rememberSaveable { mutableStateOf(viewModel.showPlaylistInitially) }
    // The panel slides up when opened from a playlist page or from the card, not on a page that follows the queue.
    var slidePanelIn by remember { mutableStateOf(viewModel.slidePlaylistIn) }
    // The item that played last while connected: the page follows only if it showed that item.
    var lastCurrentId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentId) {
        if (currentId == null) return@LaunchedEffect // disconnected (screen off): keep the last item
        // Without details the page shows its route's video, which may be playing (a downloaded file, offline).
        val pageId = loaded?.detail?.summary?.id ?: viewModel.videoId.takeIf { state !is VideoDetailUiState.Loaded }
        val wasHere = pageId != null && lastCurrentId == pageId
        lastCurrentId = currentId
        if (pageId == null || currentId == pageId) return@LaunchedEffect
        val follow = followQueue
        followQueue = false
        when {
            !MediaItems.isVideoId(currentId) -> Unit
            playlistState?.playlist != null && (wasHere || follow) -> actions.replaceVideo(currentId, playlistExpanded)
            follow -> actions.openVideo(currentId)
        }
    }
    val onPrevious = {
        controller?.let { player ->
            // seekToPrevious only changes item near the start of this one; otherwise it restarts it.
            followQueue = player.hasPreviousMediaItem() && player.currentPosition <= player.maxSeekToPreviousPosition
            player.seekToPrevious()
        }
        Unit
    }
    val onNext = {
        controller?.let { player ->
            followQueue = player.hasNextMediaItem()
            player.seekToNext()
        }
        Unit
    }
    var playerBounds by remember { mutableStateOf<android.graphics.Rect?>(null) }
    controller?.let { player ->
        val observation = rememberPlayerObservation(player)
        // Only for video: audio-only background playback has nothing to show in a window.
        PipEffect(
            enabled = (playingHere || playingWithoutDetails) && observation.isPlaying && observation.videoHeight > 0,
            player = player,
            isPlaying = observation.isPlaying,
            videoWidth = observation.videoWidth,
            videoHeight = observation.videoHeight,
            sourceRect = playerBounds,
        )
    }

    if ((fullscreen.active || inPip) && controller != null) {
        VideoPlayer(
            player = controller!!,
            isFullscreen = true,
            onToggleFullscreen = fullscreen::exit,
            modifier = Modifier.fillMaxSize(),
            sleepTimer = sleepTimer,
            onSetSleepTimer = viewModel::setSleepTimer,
            autoplay = autoplay,
            onSetAutoplay = viewModel::setAutoplay,
            onPrevious = onPrevious,
            onNext = onNext,
            isInPip = inPip,
            segments = segments,
            chapters = chapters,
            captionLanguage = captionLanguage,
            onCaptionPreference = viewModel::setCaptionPreference,
        )
        return
    }

    // Downloads: sheet, first-download folder flow, confirmation.
    var showSheet by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    if (showQueue) {
        controller?.let { QueueSheet(it, onOpenVideo = actions.openVideo, onDismiss = { showQueue = false }) }
    }
    val snackbar = remember { SnackbarHostState() }
    val folderGrant = rememberFreeTubeFolderGrant(viewModel::onFolderPicked)
    val askNotifications = rememberNotificationPermissionRequest()
    val queued = stringResource(R.string.download_queued)
    val folderFailed = stringResource(R.string.download_folder_failed)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is VideoDetailEvent.NeedFolder -> folderGrant.request(event.folderExists)
                VideoDetailEvent.WrongFolder -> folderGrant.refused()
                VideoDetailEvent.DownloadQueued -> snackbar.showSnackbar(queued)
                VideoDetailEvent.FolderUnusable -> snackbar.showSnackbar(folderFailed)
            }
        }
    }
    val saveTarget by viewModel.saveTarget.collectAsStateWithLifecycle()
    val downloadCaption by viewModel.downloadCaption.collectAsStateWithLifecycle()
    LaunchedEffect(showSheet) { if (showSheet) viewModel.onDownloadSheetOpened() }
    if (showSheet && loaded != null) {
        DownloadSheet(
            videoOptions = loaded.videoDownloads,
            audioOptions = loaded.audioDownloads,
            defaultVideo = loaded.defaultVideoDownload,
            defaultAudio = loaded.defaultAudioDownload,
            saveTo = saveTarget,
            onSaveTo = viewModel::selectSavePlaylist,
            captions = loaded.detail.streams.captions,
            caption = downloadCaption,
            onCaption = viewModel::selectDownloadCaption,
            onVideo = {
                showSheet = false
                askNotifications()
                viewModel.download(it.spec, it.estimatedBytes)
            },
            onAudio = {
                showSheet = false
                askNotifications()
                viewModel.download(it.spec, it.estimatedBytes)
            },
            onDismiss = { showSheet = false },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            // A loaded page starts with the player, whose chevron goes back.
            if (loaded == null && !playingWithoutDetails) TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val playerController = controller
            if (playingWithoutDetails && playerController != null) {
                PlayerWithoutDetails(
                    player = {
                        InlinePlayer(
                            controller = playerController,
                            onEnterFullscreen = fullscreen::enter,
                            onBack = onBack,
                            sleepTimer = sleepTimer,
                            onSetSleepTimer = viewModel::setSleepTimer,
                            autoplay = autoplay,
                            onSetAutoplay = viewModel::setAutoplay,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onBounds = { playerBounds = it },
                            segments = segments,
                            chapters = emptyList(),
                            captionLanguage = captionLanguage,
                            onCaptionPreference = viewModel::setCaptionPreference,
                        )
                    },
                    metadata = playerController.mediaMetadata,
                    error = (state as? VideoDetailUiState.Error)?.error,
                    onRetry = viewModel::load,
                )
            } else when (val s = state) {
                VideoDetailUiState.Loading -> FullScreenLoading()
                is VideoDetailUiState.Error -> FullScreenError(s.error, onRetry = viewModel::load)
                is VideoDetailUiState.Loaded -> {
                    val player = @Composable {
                        PlayerArea(
                            state = s,
                            controller = controller.takeIf { playingHere },
                            onPlay = viewModel::play,
                            onEnterFullscreen = fullscreen::enter,
                            onBack = onBack,
                            sleepTimer = sleepTimer,
                            onSetSleepTimer = viewModel::setSleepTimer,
                            autoplay = autoplay,
                            onSetAutoplay = viewModel::setAutoplay,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onBounds = { playerBounds = it },
                            segments = segments,
                            captionLanguage = captionLanguage,
                            onCaptionPreference = viewModel::setCaptionPreference,
                        )
                    }
                    val queueController = controller
                    if (inPlaylist && playlistExpanded && queueController != null && playlistState != null) {
                        // As in YouTube, the open playlist fills the page under the player.
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.zIndex(1f)) { player() }
                            val appear = remember { MutableTransitionState(!slidePanelIn) }.apply { targetState = true }
                            AnimatedVisibility(
                                visibleState = appear,
                                enter = slideInVertically { it } + fadeIn(),
                                modifier = Modifier.weight(1f),
                            ) {
                                PlaylistPanel(
                                    player = queueController,
                                    state = playlistState,
                                    onCollapse = { playlistExpanded = false },
                                    onVideoMenu = actions.openVideoMenu,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    } else {
                        VideoDetailContent(
                            detail = s.detail,
                            actions = actions,
                            subscribed = subscribed,
                            onToggleSubscription = viewModel::toggleSubscription,
                            queueSize = if (inPlaylist) 0 else controller?.let { rememberQueueState(it).videos.size } ?: 0,
                            onOpenQueue = { showQueue = true },
                            onDownload = { showSheet = true },
                            playlistCard = if (inPlaylist && playlistState != null) {
                                {
                                    PlaylistCard(
                                        playlistState,
                                        onExpand = {
                                            slidePanelIn = true
                                            playlistExpanded = true
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            player = player,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoDetailContent(
    detail: VideoDetail,
    actions: BrowseActions,
    subscribed: Boolean,
    onToggleSubscription: () -> Unit,
    queueSize: Int,
    onOpenQueue: () -> Unit,
    onDownload: () -> Unit,
    playlistCard: (@Composable () -> Unit)?,
    player: @Composable () -> Unit,
) {
    val video = detail.summary
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        // Above the next items: the seek bar's thumb straddles the player's bottom edge.
        item(key = "player") { Box(Modifier.zIndex(1f)) { player() } }
        item(key = "title") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(video.title, style = MaterialTheme.typography.titleMedium)
                val stats = listOfNotNull(
                    videoStatsLine(video).takeIf { it.isNotBlank() },
                    detail.likeCount?.let {
                        pluralStringResource(R.plurals.like_count, pluralQuantity(it), compactCount(it))
                    },
                ).joinToString(" · ")
                Text(stats, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "actions") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionButton(R.drawable.ic_download, stringResource(R.string.action_download), onDownload)
                ActionButton(R.drawable.ic_playlist_add, stringResource(R.string.action_save)) { actions.saveToPlaylist(video) }
                if (queueSize > 1) {
                    ActionButton(
                        R.drawable.ic_queue_music,
                        stringResource(R.string.queue_title) + " · " + queueSize,
                        onOpenQueue,
                    )
                }
            }
        }
        if (playlistCard != null) item(key = "playlist") { playlistCard() }
        item(key = "channel") {
            val channelUrl = video.channelUrl
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = channelUrl != null) { channelUrl?.let(actions.openChannel) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Avatar(detail.channelAvatarUrl, Modifier.size(40.dp))
                Text(
                    video.channelName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (channelUrl != null) SubscribeButton(subscribed, onToggleSubscription)
            }
        }
        if (detail.description.content.isNotBlank()) {
            item(key = "description") {
                ExpandableRichText(detail.description, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
        if (detail.chapters.isNotEmpty()) {
            item(key = "chapters-header") { SectionHeader(stringResource(R.string.video_chapters)) }
            items(detail.chapters, key = { "chapter-${it.startSec}-${it.title}" }) { chapter ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        formatDuration(chapter.startSec.toLong()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(chapter.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (detail.related.isNotEmpty()) {
            item(key = "related-header") {
                HorizontalDivider(Modifier.padding(top = 8.dp))
                SectionHeader(stringResource(R.string.video_related))
            }
            items(detail.related, key = { "related-${it.id}" }) { related ->
                VideoRow(related, onClick = { actions.openVideo(related.id) }, onMenu = { actions.openVideoMenu(related) })
            }
        }
    }
}

/** The player while this video plays; otherwise its thumbnail with a play button (or why it can't play). */
@Composable
private fun PlayerArea(
    state: VideoDetailUiState.Loaded,
    controller: Player?,
    onPlay: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onBack: () -> Unit,
    sleepTimer: SleepTimer,
    onSetSleepTimer: (Int) -> Unit,
    autoplay: Boolean,
    onSetAutoplay: (Boolean) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onBounds: (android.graphics.Rect) -> Unit,
    segments: List<PlannedSegment>,
    captionLanguage: String?,
    onCaptionPreference: (Boolean, String?) -> Unit,
) {
    if (controller != null) {
        InlinePlayer(
            controller = controller,
            onEnterFullscreen = onEnterFullscreen,
            onBack = onBack,
            sleepTimer = sleepTimer,
            onSetSleepTimer = onSetSleepTimer,
            autoplay = autoplay,
            onSetAutoplay = onSetAutoplay,
            onPrevious = onPrevious,
            onNext = onNext,
            onBounds = onBounds,
            segments = segments,
            chapters = state.detail.chapters,
            captionLanguage = captionLanguage,
            onCaptionPreference = onCaptionPreference,
        )
        return
    }
    val modifier = Modifier.playerBox(onBounds)
    Box(modifier.clickable(enabled = state.playable, onClick = onPlay), contentAlignment = Alignment.Center) {
        VideoThumbnail(state.detail.summary.thumbnailUrl, Modifier.fillMaxWidth())
        if (state.playable) {
            Icon(
                painterResource(R.drawable.ic_play_circle),
                contentDescription = stringResource(R.string.player_play_here),
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(64.dp),
            )
        } else {
            Text(
                stringResource(R.string.player_not_playable),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.6f)).padding(8.dp),
            )
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(4.dp)
                .background(Color.Black.copy(alpha = 0.35f), CircleShape),
        ) {
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_down),
                contentDescription = stringResource(R.string.player_collapse),
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

/** The player at the top of the page, not in fullscreen. */
@Composable
private fun InlinePlayer(
    controller: Player,
    onEnterFullscreen: () -> Unit,
    onBack: () -> Unit,
    sleepTimer: SleepTimer,
    onSetSleepTimer: (Int) -> Unit,
    autoplay: Boolean,
    onSetAutoplay: (Boolean) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onBounds: (android.graphics.Rect) -> Unit,
    segments: List<PlannedSegment>,
    chapters: List<Chapter>,
    captionLanguage: String?,
    onCaptionPreference: (Boolean, String?) -> Unit,
) {
    VideoPlayer(
        controller,
        isFullscreen = false,
        onToggleFullscreen = onEnterFullscreen,
        modifier = Modifier.playerBox(onBounds),
        onCollapse = onBack,
        sleepTimer = sleepTimer,
        onSetSleepTimer = onSetSleepTimer,
        autoplay = autoplay,
        onSetAutoplay = onSetAutoplay,
        onPrevious = onPrevious,
        onNext = onNext,
        segments = segments,
        chapters = chapters,
        captionLanguage = captionLanguage,
        onCaptionPreference = onCaptionPreference,
    )
}

/** 16:9 at full width; reports its bounds for picture-in-picture. */
private fun Modifier.playerBox(onBounds: (android.graphics.Rect) -> Unit): Modifier =
    fillMaxWidth().aspectRatio(16f / 9f)
        .onGloballyPositioned { onBounds(it.boundsInWindow().toAndroidRectF().toRect()) }

/**
 * The page of a video that plays while its details can't load, as a downloaded file offline: the player, the title
 * and channel its queue item carries, then why the rest is missing ([error]), or a spinner while it retries.
 */
@Composable
private fun PlayerWithoutDetails(
    player: @Composable () -> Unit,
    metadata: MediaMetadata,
    error: AppError?,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Above the next items: the seek bar's thumb straddles the player's bottom edge.
        Box(Modifier.zIndex(1f)) { player() }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            metadata.title?.let { Text(it.toString(), style = MaterialTheme.typography.titleMedium) }
            metadata.artist?.let {
                Text(it.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (error != null) ErrorState(error, onRetry) else LoadingState()
    }
}

@Composable
private fun ActionButton(icon: Int, label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}
