package io.qbase.freetube.player

import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.core.model.PlannedSegment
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

    private val _sleepTimer = MutableStateFlow<SleepTimer>(SleepTimer.Off)

    /** The service's sleep timer, from its session extras. */
    val sleepTimer: StateFlow<SleepTimer> = _sleepTimer.asStateFlow()

    private val _segments = MutableStateFlow<Pair<String?, List<PlannedSegment>>>(null to emptyList())

    /** SponsorBlock segments of the current item, with that item's media id (DESIGN.md §14.2). */
    val segments: StateFlow<Pair<String?, List<PlannedSegment>>> = _segments.asStateFlow()

    private val _lastSkip = MutableStateFlow<SkipEvent?>(null)

    /** The last automatic skip, for "Skipped sponsor · Undo". */
    val lastSkip: StateFlow<SkipEvent?> = _lastSkip.asStateFlow()

    private val listener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) = readExtras(extras)
    }

    private fun readExtras(extras: Bundle) {
        _sleepTimer.value = SleepTimer.fromExtras(extras)
        _segments.value = SegmentExtras.segments(extras)
        _lastSkip.value = SegmentExtras.lastSkip(extras)
    }

    /** A play request made before the controller connected. */
    private var pending: Pair<VideoSummary, Long?>? = null

    @OptIn(UnstableApi::class)
    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).setListener(listener).buildAsync()
        future = f
        f.addListener({
            if (future !== f) return@addListener
            val controller = runCatching { f.get() }.getOrNull() ?: return@addListener
            _controller.value = controller
            readExtras(controller.sessionExtras)
            pending?.let { (video, start) -> play(video, start) }
            pending = null
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        future?.let(MediaController::releaseFuture)
        future = null
        _controller.value = null
    }

    /**
     * Plays [video]: continues it if it is the current item and jumps to it if it is queued. Otherwise, with a
     * queue of several videos that isn't a playlist, inserts it after the current one and jumps there, so the rest
     * of the queue stays; with one or none, or when the queue is a playlist (opening another video leaves it, as in
     * YouTube), replaces it. [startPositionMs] resumes where the user stopped. The service resolves streams.
     */
    fun play(video: VideoSummary, startPositionMs: Long? = null) {
        val controller = _controller.value ?: run {
            pending = video to startPositionMs
            return
        }
        val index = controller.indexOf(video.id)
        val start = startPositionMs ?: C.TIME_UNSET
        when {
            index == controller.currentMediaItemIndex && index >= 0 -> Unit
            index >= 0 -> controller.seekTo(index, start)
            controller.mediaItemCount > 1 && QueueSource.from(controller.playlistMetadata) == null -> {
                val at = controller.currentMediaItemIndex + 1
                controller.addMediaItem(at, MediaItems.of(video))
                controller.seekTo(at, start)
            }
            else -> {
                controller.playlistMetadata = MediaMetadata.EMPTY
                if (startPositionMs != null) {
                    controller.setMediaItem(MediaItems.of(video), startPositionMs)
                } else {
                    controller.setMediaItem(MediaItems.of(video))
                }
            }
        }
        controller.prepare()
        controller.play()
    }

    /**
     * Replaces the queue with [videos] and plays from [startIndex] (a playlist's "Play all", or a tap on one of its
     * videos). [playlist] marks the queue as that playlist: the video page then shows it (DESIGN.md §7.4).
     */
    fun playAll(videos: List<VideoSummary>, startIndex: Int = 0, playlist: PlaylistContext? = null) {
        if (videos.isEmpty()) return
        val controller = _controller.value ?: return
        controller.shuffleModeEnabled = false // a downloaded playlist may have turned it on
        controller.playlistMetadata = QueueSource.metadata(playlist)
        controller.setMediaItems(videos.map(MediaItems::of), startIndex.coerceIn(videos.indices), C.TIME_UNSET)
        controller.prepare()
        controller.play()
    }

    /**
     * Puts [video] right after the current item (moving it if it is queued already). If nothing is queued, plays
     * it; if the queue has played to its end, the service continues with it.
     */
    fun playNext(video: VideoSummary) {
        val controller = _controller.value ?: return
        if (controller.mediaItemCount == 0) return play(video)
        val current = controller.currentMediaItemIndex
        val existing = controller.indexOf(video.id)
        when {
            existing == current -> Unit
            existing >= 0 -> controller.moveMediaItem(existing, if (existing > current) current + 1 else current)
            else -> controller.addMediaItem(current + 1, MediaItems.of(video))
        }
    }

    /** Appends [video] unless it is queued already. Plays it if nothing is queued (or, in the service, if the queue had ended). */
    fun addToQueue(video: VideoSummary) {
        val controller = _controller.value ?: return
        if (controller.mediaItemCount == 0) return play(video)
        if (controller.indexOf(video.id) < 0) controller.addMediaItem(MediaItems.of(video))
    }

    private fun Player.indexOf(videoId: String): Int =
        (0 until mediaItemCount).firstOrNull { getMediaItemAt(it).mediaId == videoId } ?: -1

    /**
     * Plays a downloaded file. The media id stays the video id, so the video page and mini player treat it
     * as that video; the service plays [fileUri] instead of resolving streams.
     */
    fun playFile(videoId: String, title: String, channel: String, thumbnailUrl: String?, fileUri: Uri) =
        playFiles(listOf(LocalFile(videoId, title, channel, thumbnailUrl, null, fileUri)))

    /**
     * Replaces the queue with downloaded files and plays from [startIndex] (a download playlist's Play all,
     * DESIGN.md §6.8). With [shuffle], the player's shuffle mode is on and playback starts at a random file.
     */
    fun playFiles(files: List<LocalFile>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (files.isEmpty()) return
        val controller = _controller.value ?: return
        val start = if (shuffle) files.indices.random() else startIndex.coerceIn(files.indices)
        controller.shuffleModeEnabled = shuffle
        controller.playlistMetadata = MediaMetadata.EMPTY
        controller.setMediaItems(files.map(LocalFile::toMediaItem), start, C.TIME_UNSET)
        controller.prepare()
        controller.play()
    }

    /** Minutes from now, [SleepTimer.END_OF_VIDEO], or 0 to cancel. */
    fun setSleepTimer(minutes: Int) {
        _controller.value?.sendCustomCommand(SleepTimer.COMMAND, SleepTimer.args(minutes))
    }

    /** Replays the segment that was just skipped automatically. */
    fun undoSkip() {
        _controller.value?.sendCustomCommand(SegmentExtras.UNDO_SKIP, Bundle.EMPTY)
    }

    /** Stops playback and clears the queue (the mini player's close button). */
    fun stop() {
        _controller.value?.run {
            stop()
            clearMediaItems()
        }
    }
}

/**
 * A downloaded file to play. [mediaId] is the video id when the file has one (history and SponsorBlock then work
 * as for the video), otherwise [MediaItems.fileMediaId].
 */
data class LocalFile(
    val mediaId: String,
    val title: String,
    val artist: String?,
    val artworkUri: String?,
    val durationMs: Long?,
    val uri: Uri,
) {
    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setArtworkUri(artworkUri?.toUri())
                .setDurationMs(durationMs)
                .build(),
        )
        .build()
}
