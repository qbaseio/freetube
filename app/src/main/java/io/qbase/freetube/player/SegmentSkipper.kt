package io.qbase.freetube.player

import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import io.qbase.freetube.core.model.PlannedSegment
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.data.prefs.Settings
import io.qbase.freetube.data.sponsorblock.SponsorBlockRepository
import io.qbase.freetube.data.sponsorblock.planSegments
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * SponsorBlock in [PlaybackService] (DESIGN.md §14.2): fetches the current item's segments and skips the
 * auto-skip ones with [PlayerMessage]s at their start, delivered on the main thread. Messages fire when
 * playback reaches a position, so skipping also works with the screen off, and a seek into the middle of a
 * segment (the user wants to watch it) doesn't skip it.
 */
@UnstableApi
class SegmentSkipper(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val repository: SponsorBlockRepository,
    /** Called whenever [segments] or [lastSkip] change, to republish the session extras. */
    private val onChanged: () -> Unit,
) {
    var segments: List<PlannedSegment> = emptyList()
        private set
    var mediaId: String? = null
        private set
    var lastSkip: SkipEvent? = null
        private set

    private var settings = Settings()
    private var fetchJob: Job? = null
    private val messages = mutableListOf<PlayerMessage>()
    /** Segment starts the user undid on the current item: not skipped again. */
    private val undone = mutableSetOf<Long>()
    private var seq = 0

    fun onSettings(new: Settings) {
        val changed = new.sponsorBlockEnabled != settings.sponsorBlockEnabled ||
            new.sponsorBlockActions != settings.sponsorBlockActions ||
            new.sponsorBlockServer != settings.sponsorBlockServer
        settings = new
        if (changed) reload()
    }

    /** The current item changed (or its duration became known): fetch and plan its segments. */
    fun reload() {
        fetchJob?.cancel()
        clear()
        val item = player.currentMediaItem ?: return publish()
        if (!settings.sponsorBlockEnabled) return publish()
        if (!MediaItems.isVideoId(item.mediaId)) return publish() // a downloaded file without a video id
        val id = item.mediaId
        val index = player.currentMediaItemIndex
        val wanted = settings.sponsorBlockActions.filterValues { it != SegmentAction.OFF }.keys
        val actions = settings.sponsorBlockActions
        val server = settings.sponsorBlockServer
        fetchJob = scope.launch {
            val found = repository.segments(server, id, wanted)
            // The user may have moved on while the request ran.
            if (player.currentMediaItem?.mediaId != id) return@launch
            val durationMs = MediaItems.toVideo(item).durationSec?.times(1000)
                ?: player.duration.takeIf { it > 0 }
            segments = planSegments(found, actions, durationMs)
            mediaId = id
            segments.filter { it.action == SegmentAction.AUTO_SKIP }.forEach { schedule(index, id, it) }
            publish()
        }
    }

    private fun schedule(index: Int, id: String, planned: PlannedSegment) {
        val segment = planned.segment
        messages += player.createMessage { _, _ ->
            if (player.currentMediaItem?.mediaId != id || segment.startMs in undone) return@createMessage
            // Only if playback really is inside the segment (not, say, after a seek that crossed it backwards).
            if (player.currentPosition !in (segment.startMs - TOLERANCE_MS) until segment.endMs) return@createMessage
            player.seekTo(segment.endMs)
            lastSkip = SkipEvent(segment.category, segment.startMs, System.currentTimeMillis(), ++seq)
            publish()
        }
            .setLooper(Looper.getMainLooper())
            .setPosition(index, segment.startMs)
            .setDeleteAfterDelivery(false)
            .send()
    }

    /** "Undo" on the skipped message: go back to the segment's start and play it this time. */
    fun undoLastSkip() {
        val skip = lastSkip ?: return
        if (player.currentMediaItem?.mediaId != mediaId) return
        undone += skip.fromMs
        player.seekTo(skip.fromMs)
        lastSkip = null
        publish()
    }

    private fun clear() {
        messages.forEach { it.cancel() }
        messages.clear()
        undone.clear()
        segments = emptyList()
        mediaId = null
        lastSkip = null
    }

    private fun publish() = onChanged()

    fun release() {
        fetchJob?.cancel()
        clear()
    }

    private companion object {
        const val TOLERANCE_MS = 500L
    }
}
