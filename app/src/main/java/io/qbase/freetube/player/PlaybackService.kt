package io.qbase.freetube.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import java.util.Locale
import androidx.media3.common.Tracks
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.core.net.toUri
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.session.MediaSession
import androidx.media3.session.CacheBitmapLoader
import coil3.SingletonImageLoader
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.MainActivity
import io.qbase.freetube.core.logging.LogLevel
import io.qbase.freetube.core.logging.appLog
import io.qbase.freetube.core.logging.redactStreamUrls
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.PageCursor
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.prefs.BackgroundMode
import io.qbase.freetube.data.prefs.Settings
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.extractor.YoutubeLinks
import io.qbase.freetube.data.repository.BrowseRepository
import io.qbase.freetube.data.repository.HistoryRepository
import io.qbase.freetube.data.repository.PlaybackSessionRepository
import io.qbase.freetube.data.repository.SavedItem
import io.qbase.freetube.data.repository.SavedSession
import io.qbase.freetube.data.repository.SavedState
import io.qbase.freetube.data.repository.VideoRepository
import io.qbase.freetube.data.sponsorblock.SponsorBlockRepository
import io.qbase.freetube.download.storage.DownloadFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Owns the one ExoPlayer of the app (DESIGN.md §7). The UI never holds the player: it connects
 * through a MediaController ([PlayerConnection]), so playback survives the screen turning off and the
 * app going to the background. Media3 runs this as a `mediaPlayback` foreground service while playing.
 */
@UnstableApi
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject lateinit var resolver: PlaybackResolver
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var mediaSourceFactory: MediaSource.Factory
    @Inject lateinit var downloadFolder: DownloadFolder
    @Inject lateinit var history: HistoryRepository
    @Inject lateinit var videos: VideoRepository
    @Inject lateinit var sponsorBlock: SponsorBlockRepository
    @Inject lateinit var browse: BrowseRepository
    @Inject lateinit var sessions: PlaybackSessionRepository

    private val scope = MainScope()
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private var settings = Settings()
    /** Whether the current item's captions were set from the settings yet (see [applyCaptions]). */
    private var captionsApplied = false

    /** Re-resolving after HTTP 403s, without looping on an item whose fresh URLs fail too. */
    private val forbiddenRetries = ForbiddenRetries()

    /** The current item as of the last transition, to mark it watched when playback moves on by itself. */
    private var historyItem: MediaItem? = null

    private var sleepTimer: SleepTimer = SleepTimer.Off
    private var sleepJob: Job? = null
    private var autoplayJob: Job? = null
    private var continuationJob: Job? = null

    /** How far the service has paged the queue's YouTube playlist; reset when the playlist changes. */
    private var playlistPages: PlaylistPages? = null

    private class PlaylistPages(val url: String, var next: PageCursor?)
    private lateinit var skipper: SegmentSkipper
    private var eventLogger: EventLogger? = null

    /** False until the saved session was read: the player's empty start must not overwrite it (DESIGN.md §7.6). */
    private var sessionRestored = false
    /** Keeps session writes in order; the lock is fair. */
    private val sessionWrites = Mutex()

    override fun onCreate() {
        super.onCreate()
        val renderers = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            // Skips decoders that failed while decoding, see onPlayerError.
            .setMediaCodecSelector(FailedDecoders.selector)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Partial wake lock + Wi-Fi lock while playing, so playback continues with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(playerListener)

        session = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            // Artwork through Coil's cache, so downloaded files keep theirs offline; cached per Uri as by default.
            .setBitmapLoader(CacheBitmapLoader(CoilBitmapLoader(this, SingletonImageLoader.get(this), scope)))
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

        skipper = SegmentSkipper(player, scope, sponsorBlock, onChanged = ::publishExtras)
        scope.launch {
            settingsRepository.settings.collect {
                settings = it
                skipper.onSettings(it)
                applyLogging(it.loggingEnabled && it.loggingLevel <= LogLevel.DEBUG)
            }
        }
        // Watch history: the position is saved every few seconds while playing, and on pause.
        scope.launch {
            while (true) {
                delay(HISTORY_SAVE_INTERVAL_MS)
                if (player.isPlaying) {
                    saveHistory()
                    saveSessionState()
                }
            }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
        scope.launch { restoreSession() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!settings.keepPlayingOnTaskRemoved || !player.playWhenReady || player.mediaItemCount == 0) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(appVisibility)
        skipper.release()
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val builder = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            // Only the app itself sets the sleep timer.
            if (controller.packageName == packageName) {
                builder.setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SleepTimer.COMMAND)
                        .add(SegmentExtras.UNDO_SKIP)
                        .build(),
                )
            }
            return builder.build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == SegmentExtras.ACTION_UNDO_SKIP) {
                skipper.undoLastSkip()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction != SleepTimer.ACTION) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            val minutes = args.getInt(SleepTimer.ARG_MINUTES)
            setSleepTimer(
                when {
                    minutes == SleepTimer.END_OF_VIDEO -> SleepTimer.EndOfVideo
                    minutes > 0 -> SleepTimer.At(System.currentTimeMillis() + minutes * 60_000L)
                    else -> SleepTimer.Off
                },
            )
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /**
         * Controllers send items with only a media id (the video id) and metadata. Each gets a placeholder URI;
         * [ResolvingMediaSource] fetches its streams when the player prepares it (DESIGN.md §7.4), so adding a
         * whole playlist costs no requests.
         *
         * Answered synchronously on purpose: the session applies the next commands of the controller (a seek
         * to the added item, play) only in order if this future is already complete.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = try {
            Futures.immediateFuture(mediaItems.map(::playableItem).toMutableList())
        } catch (e: IllegalArgumentException) {
            Futures.immediateFailedFuture(e)
        } catch (e: SecurityException) {
            Futures.immediateFailedFuture(e)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            forbiddenRetries.clear()
            skipper.reload()
            // Queued items are resolved only now, so their plan isn't known yet: reset quality for every item.
            applyDefaultQuality()
            captionsApplied = false
            val previous = historyItem
            historyItem = mediaItem
            if (previous != null && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                // It played to the end: save it as watched, so it starts over next time.
                MediaItems.toVideo(previous).durationSec?.let { saveHistory(previous, it * 1000) }
            }
            continuePlaylist()
            saveSessionState()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // Also while paused, when nothing else saves the position.
            if (reason == Player.DISCONTINUITY_REASON_SEEK) saveSessionState()
        }

        override fun onRepeatModeChanged(repeatMode: Int) = saveSessionState()

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = saveSessionState()

        override fun onTracksChanged(tracks: Tracks) = applyCaptions(tracks)

        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
            playlistPages = null
            continuationJob?.cancel()
            saveSessionState()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) player.currentMediaItem?.let { forbiddenRetries.onPlaying(it.mediaId) }
            saveHistory()
            saveSessionState()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // "End of video" paused the player: the timer is done.
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) setSleepTimer(SleepTimer.Off)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                if (sleepTimer == SleepTimer.EndOfVideo) setSleepTimer(SleepTimer.Off) else autoplayRelated()
            }
        }

        /**
         * Videos added after the queue played to its end ("Add to queue", "Play next") start playing. This lives
         * here rather than in the controller: the controller's follow-up seek isn't applied in order with the add.
         */
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
            saveSession()
            // A cleared queue is no longer a playlist ("Clear queue", the mini player's close button).
            if (timeline.isEmpty) {
                if (player.playlistMetadata != MediaMetadata.EMPTY) player.playlistMetadata = MediaMetadata.EMPTY
                return
            }
            continuePlaylist()
            if (player.playbackState == Player.STATE_ENDED && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.play()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem ?: return
            val status = error.httpStatus()
            appLog.warning(
                redactStreamUrls(
                    "Playback error on ${item.mediaId}: ${error.errorCodeName}" +
                        (status?.let { " (HTTP $it)" } ?: "") + ": ${error.cause ?: error.message}",
                ),
            )
            val failedDecoder = error.failedDecoderName()
            when {
                // The decoder started but can't decode this stream: go on with the next decoder, at the same position.
                failedDecoder != null && FailedDecoders.add(failedDecoder) -> {
                    appLog.warning("Decoder $failedDecoder failed on ${item.mediaId}: trying the next decoder")
                    player.prepare()
                }
                status in EXPIRED_URL_STATUSES && forbiddenRetries.onForbidden(item.mediaId) -> {
                    appLog.info("HTTP $status on ${item.mediaId}: resolving its streams again")
                    refreshExpiredItem(item)
                }
                // A queued video that can't be played (removed, private, …): go on with the queue.
                error.isResolveFailure() && player.hasNextMediaItem() -> {
                    appLog.info("Skipping ${item.mediaId}: it can't be resolved")
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        }
    }

    /**
     * Media3's `EventLogger` logs player events only while in-app logging is on at Debug or lower (DESIGN.md
     * §15.2): it is verbose, and logs at debug level, so above Debug its lines would only be dropped.
     */
    private fun applyLogging(enabled: Boolean) {
        val current = eventLogger
        if (enabled && current == null) {
            eventLogger = EventLogger().also(player::addAnalyticsListener)
        } else if (!enabled && current != null) {
            player.removeAnalyticsListener(current)
            eventLogger = null
        }
    }

    /** Sets the timer and tells controllers through the session extras. */
    private fun setSleepTimer(timer: SleepTimer) {
        sleepTimer = timer
        sleepJob?.cancel()
        sleepJob = null
        player.pauseAtEndOfMediaItems = timer == SleepTimer.EndOfVideo
        if (timer is SleepTimer.At) {
            sleepJob = scope.launch {
                delay(timer.endsAtEpochMs - System.currentTimeMillis())
                player.pause()
                setSleepTimer(SleepTimer.Off)
            }
        }
        publishExtras()
    }

    /** Sleep timer and SponsorBlock state for controllers. */
    private fun publishExtras() {
        val extras = sleepTimer.toExtras()
        SegmentExtras.put(extras, skipper.mediaId, skipper.segments, skipper.lastSkip)
        session?.setSessionExtras(extras)
    }

    /**
     * The queue played to its end: with "Autoplay related videos" on, append the first related video; the
     * timeline listener then plays it. Runs here so it also works with the screen off.
     */
    private fun autoplayRelated() {
        if (!settings.autoplayRelated || autoplayJob?.isActive == true) return
        val current = player.currentMediaItem ?: return
        // A downloaded file plays offline: don't reach for the network.
        if (!MediaItems.isPlaceholder(current)) return
        autoplayJob = scope.launch {
            val detail = (videos.getVideoDetail(current.mediaId) as? Outcome.Success)?.value ?: return@launch
            val queued = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            val next = pickAutoplayNext(detail.related, queued) ?: return@launch
            // The user may have started something else meanwhile.
            if (player.playbackState == Player.STATE_ENDED && player.currentMediaItem?.mediaId == current.mediaId) {
                player.addMediaItem(playableItem(MediaItems.of(next)))
            }
        }
    }

    /**
     * The queue is a YouTube playlist and close to its end: append the playlist's next videos (DESIGN.md §7.4).
     * The UI queues only the pages it loaded; this runs here so long playlists also go on with the screen off.
     */
    private fun continuePlaylist() {
        val url = QueueSource.from(player.playlistMetadata)?.url ?: return
        if (continuationJob?.isActive == true) return
        if (!needsPlaylistContinuation(player.currentMediaItemIndex, player.mediaItemCount)) return
        val known = playlistPages?.takeIf { it.url == url }
        if (known != null && known.next == null) return // paged to the end
        continuationJob = scope.launch {
            val pages = known ?: when (val first = browse.playlist(url)) {
                is Outcome.Success -> PlaylistPages(url, first.value.firstPage.next).also { playlistPages = it }
                is Outcome.Failure -> {
                    appLog.warning("Can't continue the playlist: ${first.error}")
                    return@launch
                }
            }
            val queued = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            var append = emptyList<VideoSummary>()
            // Pages the UI had loaded are queued already: skip ahead to the first page with new videos.
            while (append.isEmpty()) {
                val cursor = pages.next ?: break
                val page = when (val result = browse.playlistPage(url, cursor)) {
                    is Outcome.Success -> result.value
                    is Outcome.Failure -> {
                        appLog.warning("Can't continue the playlist: ${result.error}")
                        return@launch
                    }
                }
                pages.next = page.next
                append = pickPlaylistAppend(page.items, queued)
            }
            // The user may have started something else meanwhile.
            if (append.isEmpty() || QueueSource.from(player.playlistMetadata)?.url != url) return@launch
            appLog.info("Playlist continues: queued ${append.size} more videos")
            player.addMediaItems(append.map { playableItem(MediaItems.of(it)) })
        }
    }

    /** A controller's item made playable: a granted downloaded file, or a placeholder for [ResolvingMediaSource]. */
    private fun playableItem(item: MediaItem): MediaItem {
        // Controllers are untrusted, and a controller's localConfiguration (URI, MIME type, DRM license URL, ...)
        // survives IPC: never play it as sent. Rebuild the item from its id, metadata and a URI checked here.
        val uri = item.requestMetadata.mediaUri
            // An item taken from the session's own queue carries its placeholder; any other URI is a file.
            ?: item.localConfiguration?.uri?.takeUnless { it.scheme == MediaItems.SCHEME }
        val playUri = if (uri != null) {
            // A downloaded file: play it only if it lies in a folder the user granted.
            if (!downloadFolder.isInGrantedFolder(uri)) throw SecurityException("not a downloaded file: $uri")
            uri
        } else {
            require(YoutubeLinks.parseVideoId(item.mediaId) == item.mediaId) { "not a video id: ${item.mediaId}" }
            MediaItems.videoUri(item.mediaId)
        }
        return MediaItem.Builder()
            .setMediaId(item.mediaId)
            .setMediaMetadata(item.mediaMetadata)
            .setRequestMetadata(item.requestMetadata)
            .setUri(playUri)
            .build()
    }

    private fun saveHistory(item: MediaItem? = player.currentMediaItem, positionMs: Long = player.currentPosition) {
        item ?: return
        if (!MediaItems.isVideoId(item.mediaId)) return // a file without a video id isn't a video to remember
        val video = MediaItems.toVideo(item)
        if (video.title.isBlank()) return
        scope.launch { history.record(video, positionMs) }
    }

    /**
     * Puts the queue back that was playing when Android stopped this service or the process (DESIGN.md §7.6): paused,
     * and not prepared, so opening the app costs no requests and posts no notification.
     */
    private suspend fun restoreSession() {
        try {
            val saved = sessions.load() ?: return
            settings = settingsRepository.settings.first() // the restored item gets its quality from them
            // The user already started something else.
            if (player.mediaItemCount > 0) return
            val plan = planRestore(saved, ::restoredItem) ?: return
            player.repeatMode = saved.state.repeatMode
            player.shuffleModeEnabled = saved.state.shuffle
            player.playlistMetadata = QueueSource.metadata(saved.state.playlist)
            player.setMediaItems(plan.items, plan.index, plan.positionMs)
            appLog.info("Restored a queue of ${plan.items.size}, item ${plan.index + 1} at ${plan.positionMs / 1000} s")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appLog.warning("Can't restore the last queue: $e")
        } finally {
            sessionRestored = true
            // Anything started meanwhile replaces the saved queue.
            if (player.mediaItemCount > 0) saveSession()
        }
    }

    /** Null if the item can't be played any more: a file in a folder whose grant is gone. */
    private fun restoredItem(saved: SavedItem): MediaItem? = try {
        val item = MediaItems.of(saved.video)
        playableItem(
            if (saved.fileUri == null) {
                item
            } else {
                item.buildUpon()
                    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(saved.fileUri.toUri()).build())
                    .build()
            },
        )
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Saves the whole queue, or forgets it once it is empty (closed or cleared by the user). */
    private fun saveSession() {
        if (!sessionRestored) return
        if (player.mediaItemCount == 0) return writeSession { sessions.clear() }
        val items = (0 until player.mediaItemCount).map {
            val item = player.getMediaItemAt(it)
            SavedItem(MediaItems.toVideo(item), item.requestMetadata.mediaUri?.toString())
        }
        val session = SavedSession(items, sessionState())
        writeSession { sessions.save(session) }
    }

    /** Saves only where playback is in the queue. */
    private fun saveSessionState() {
        if (!sessionRestored || player.mediaItemCount == 0) return
        val state = sessionState()
        writeSession { sessions.saveState(state) }
    }

    private fun sessionState() = SavedState(
        index = player.currentMediaItemIndex,
        positionMs = player.currentPosition,
        repeatMode = player.repeatMode,
        shuffle = player.shuffleModeEnabled,
        playlist = QueueSource.from(player.playlistMetadata),
    )

    /** NonCancellable: stopping the service pauses the player, and that last position must still be written. */
    private fun writeSession(write: suspend () -> Unit) {
        scope.launch(NonCancellable) { sessionWrites.withLock { write() } }
    }

    /** "Auto" quality: no fixed track, ABR capped at the default height for the current network. */
    private fun applyDefaultQuality() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setMaxVideoSize(Int.MAX_VALUE, resolver.targetHeight(settings))
            .build()
    }

    /**
     * Captions (DESIGN.md §16): once the item's tracks are known, show the remembered language if captions are on,
     * or turn them off. Here and not in the UI, so every item gets the same rule, also one that starts with the
     * screen off. Later choices come from the controllers. When the item's tracks are rebuilt (re-resolved after a
     * 403), the override points to tracks that are gone: the same track is selected again in the new ones.
     */
    private fun applyCaptions(tracks: Tracks) {
        val captions = tracks.captionTracks()
        if (captions.isEmpty()) return
        val params = player.trackSelectionParameters
        val stillSelected = params.selectedCaption(captions) != null
        if (captionsApplied && (stillSelected || params.selectedCaptionId() == null)) return
        val choice = if (captionsApplied) {
            captions.firstOrNull { it.choice.id == params.selectedCaptionId() }
        } else if (settings.captionsEnabled) {
            pickCaptionTrack(captions.map { it.choice }, settings.captionLanguage, Locale.getDefault().toLanguageTag())
                ?.let { picked -> captions.first { it.choice == picked } }
        } else {
            null
        }
        captionsApplied = true
        player.trackSelectionParameters = params.withCaption(choice)
    }

    /**
     * Stream URLs expire, and YouTube also refuses unexpired ones at times (DESIGN.md §7.2): resolve fresh ones
     * and continue at the same position.
     */
    private fun refreshExpiredItem(item: MediaItem) {
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        scope.launch {
            val fresh = resolver.resolve(item.mediaId, forceRefresh = true) as? Outcome.Success ?: return@launch
            if (player.currentMediaItem?.mediaId != item.mediaId) return@launch
            player.replaceMediaItem(index, fresh.value)
            player.seekTo(index, position)
            player.prepare()
            player.play()
        }
    }

    /** Background mode (DESIGN.md §7.2): with "audio only", stop fetching video while no UI is visible. */
    private val appVisibility = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = setVideoDisabled(false)

        override fun onStop(owner: LifecycleOwner) {
            if (settings.backgroundMode == BackgroundMode.AUDIO_ONLY) setVideoDisabled(true)
        }
    }

    private fun setVideoDisabled(disabled: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)
            .build()
    }

    private companion object {
        val EXPIRED_URL_STATUSES = setOf(403, 410)
        const val HISTORY_SAVE_INTERVAL_MS = 5_000L

        fun PlaybackException.isResolveFailure(): Boolean =
            generateSequence<Throwable>(cause) { it.cause }.any { it is ResolvingMediaSource.ResolveException }

        fun PlaybackException.httpStatus(): Int? =
            generateSequence<Throwable>(cause) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()
                ?.responseCode
    }
}
