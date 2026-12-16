package io.qbase.freetube.player

import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.MainActivity
import io.qbase.freetube.core.model.AppException
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.data.prefs.BackgroundMode
import io.qbase.freetube.data.prefs.Settings
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.download.storage.DownloadFolder
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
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

    private val scope = MainScope()
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private var settings = Settings()

    /** Items already re-resolved after an HTTP 403, so an item that keeps failing doesn't loop. */
    private val refreshedAfterForbidden = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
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
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

        scope.launch { settingsRepository.settings.collect { settings = it } }
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!settings.keepPlayingOnTaskRemoved || !player.playWhenReady || player.mediaItemCount == 0) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(appVisibility)
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private val sessionCallback = object : MediaSession.Callback {
        /** Controllers send items with only a media id (the video id); resolve them to playable items here. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            mediaItems.map { item ->
                if (item.localConfiguration != null) return@map item
                // A downloaded file: play it only if it lies in a folder the user granted (controllers are untrusted).
                item.requestMetadata.mediaUri?.let { uri ->
                    if (!downloadFolder.isInGrantedFolder(uri)) throw SecurityException("not a downloaded file: $uri")
                    return@map item.buildUpon().setUri(uri).build()
                }
                when (val resolved = resolver.resolve(item.mediaId)) {
                    is Outcome.Success -> resolved.value
                    is Outcome.Failure -> throw AppException(resolved.error)
                }
            }.toMutableList()
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            refreshedAfterForbidden.clear()
            if (mediaItem?.localConfiguration?.tag is PlaybackPlan.Dash) applyDefaultQuality()
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem ?: return
            if (error.httpStatus() in EXPIRED_URL_STATUSES && refreshedAfterForbidden.add(item.mediaId)) {
                refreshExpiredItem(item)
            }
        }
    }

    /** "Auto" quality: no fixed track, ABR capped at the default height for the current network. */
    private fun applyDefaultQuality() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setMaxVideoSize(Int.MAX_VALUE, resolver.targetHeight(settings))
            .build()
    }

    /** Stream URLs expire (DESIGN.md §7.2): resolve fresh ones and continue at the same position. */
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

        fun PlaybackException.httpStatus(): Int? =
            generateSequence<Throwable>(cause) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()
                ?.responseCode
    }
}
