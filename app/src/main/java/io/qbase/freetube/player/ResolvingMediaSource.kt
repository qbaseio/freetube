package io.qbase.freetube.player

import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.Allocator
import io.qbase.freetube.core.model.AppException
import io.qbase.freetube.core.model.Outcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * A queued video whose stream URLs are fetched only when the player prepares it (DESIGN.md §7.4).
 *
 * ExoPlayer prepares playlist items lazily (`useLazyPreparation`, on by default): a source is prepared when the
 * player creates its first period, that is when the item is about to play or the player buffers ahead into it.
 * So a long queue costs no requests up front, and URLs are fresh when an item plays. Until [resolve] returns,
 * the player shows the item as buffering.
 */
@UnstableApi
class ResolvingMediaSource(
    private val mediaItem: MediaItem,
    private val resolve: suspend (videoId: String) -> Outcome<MediaItem>,
    private val createSource: (MediaItem) -> MediaSource,
) : CompositeMediaSource<Unit>() {

    private var scope: CoroutineScope? = null
    private var child: MediaSource? = null
    private var error: IOException? = null

    override fun getMediaItem(): MediaItem = mediaItem

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        // Called on the playback thread; results are handed back to it.
        val handler: Handler = Util.createHandlerForCurrentLooper()
        val resolveScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = resolveScope
        resolveScope.launch {
            val result = resolve(mediaItem.mediaId)
            handler.post {
                if (scope !== resolveScope) return@post // released meanwhile
                when (result) {
                    is Outcome.Success -> createSource(result.value).also {
                        child = it
                        prepareChildSource(Unit, it)
                    }
                    is Outcome.Failure -> error = ResolveException(AppException(result.error))
                }
            }
        }
    }

    override fun maybeThrowSourceInfoRefreshError() {
        error?.let { throw it }
        super.maybeThrowSourceInfoRefreshError()
    }

    override fun onChildSourceInfoRefreshed(childSourceId: Unit, mediaSource: MediaSource, newTimeline: Timeline) {
        refreshSourceInfo(newTimeline)
    }

    // The player asks for periods only after this source published a timeline, i.e. once [child] exists.
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        checkNotNull(child).createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        checkNotNull(child).releasePeriod(mediaPeriod)
    }

    override fun releaseSourceInternal() {
        super.releaseSourceInternal() // releases the child
        scope?.cancel()
        scope = null
        child = null
        error = null
    }

    /** Resolving the video failed; [cause] carries the [io.qbase.freetube.core.model.AppError]. */
    class ResolveException(cause: AppException) : IOException(PlaybackErrors.message(cause.error), cause)
}
