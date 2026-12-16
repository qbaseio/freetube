package io.qbase.freetube.player

import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.core.model.VideoSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The UI's handle on [PlaybackService]. MainActivity connects in onStart and releases in onStop;
 * playback itself keeps running in the service.
 */
@Singleton
class PlayerConnection @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private var future: ListenableFuture<MediaController>? = null
    private val _controller = MutableStateFlow<MediaController?>(null)

    /** Null while disconnected. */
    val controller: StateFlow<MediaController?> = _controller.asStateFlow()

    /** A play request made before the controller connected. */
    private var pending: VideoSummary? = null

    @OptIn(UnstableApi::class)
    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            if (future !== f) return@addListener
            val controller = runCatching { f.get() }.getOrNull() ?: return@addListener
            _controller.value = controller
            pending?.let { play(it) }
            pending = null
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        future?.let(MediaController::releaseFuture)
        future = null
        _controller.value = null
    }

    /** Plays [video] unless it is already the current item; the service resolves its streams. */
    fun play(video: VideoSummary) {
        val controller = _controller.value ?: run {
            pending = video
            return
        }
        if (controller.currentMediaItem?.mediaId != video.id) {
            controller.setMediaItem(
                MediaItem.Builder()
                    .setMediaId(video.id)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(video.title)
                            .setArtist(video.channelName)
                            .setArtworkUri(video.thumbnailUrl?.toUri())
                            .build(),
                    )
                    .build(),
            )
            controller.prepare()
        }
        controller.play()
    }

    /**
     * Plays a downloaded file. The media id stays the video id, so the video page and mini player treat it
     * as that video; the service plays [fileUri] instead of resolving streams.
     */
    fun playFile(videoId: String, title: String, channel: String, thumbnailUrl: String?, fileUri: Uri) {
        val controller = _controller.value ?: return
        controller.setMediaItem(
            MediaItem.Builder()
                .setMediaId(videoId)
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(fileUri).build())
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(channel)
                        .setArtworkUri(thumbnailUrl?.toUri())
                        .build(),
                )
                .build(),
        )
        controller.prepare()
        controller.play()
    }

    /** Stops playback and clears the queue (the mini player's close button). */
    fun stop() {
        _controller.value?.run {
            stop()
            clearMediaItems()
        }
    }
}
