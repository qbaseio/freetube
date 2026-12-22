package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.db.PlaybackQueueEntity
import io.qbase.freetube.data.db.PlaybackSessionDao
import io.qbase.freetube.data.db.PlaybackStateEntity
import io.qbase.freetube.data.db.VideoColumns
import io.qbase.freetube.player.PlaylistContext
import javax.inject.Inject
import javax.inject.Singleton

/** A queue entry to play again. [video]'s id is the media id; [fileUri] is set for a downloaded file. */
data class SavedItem(val video: VideoSummary, val fileUri: String? = null)

/** Where playback is in the queue, and how the queue plays. */
data class SavedState(
    val index: Int,
    val positionMs: Long,
    val repeatMode: Int = 0,
    val shuffle: Boolean = false,
    val playlist: PlaylistContext? = null,
)

data class SavedSession(val items: List<SavedItem>, val state: SavedState)

/**
 * The player's queue on disk (DESIGN.md §7.6). Android stops the paused playback service, or the whole process,
 * soon after the user leaves the app; [io.qbase.freetube.player.PlaybackService] saves here and restores from here.
 */
@Singleton
class PlaybackSessionRepository @Inject constructor(
    private val dao: PlaybackSessionDao,
) {
    suspend fun load(): SavedSession? {
        val state = dao.state() ?: return null
        val items = dao.queue().map { SavedItem(it.video.toSummary(), it.fileUri) }
        return if (items.isEmpty()) null else SavedSession(items, state.toModel())
    }

    suspend fun save(session: SavedSession) = dao.replace(
        session.items.mapIndexed { index, item -> PlaybackQueueEntity(index, VideoColumns.of(item.video), item.fileUri) },
        session.state.toEntity(),
    )

    suspend fun saveState(state: SavedState) = dao.setState(state.toEntity())

    suspend fun clear() = dao.clear()

    private fun PlaybackStateEntity.toModel() = SavedState(
        index = currentIndex,
        positionMs = positionMs,
        repeatMode = repeatMode,
        shuffle = shuffle,
        playlist = playlistName?.let { PlaylistContext(it, playlistUploader, playlistUrl, playlistCount) },
    )

    private fun SavedState.toEntity() = PlaybackStateEntity(
        currentIndex = index,
        positionMs = positionMs.coerceAtLeast(0),
        repeatMode = repeatMode,
        shuffle = shuffle,
        playlistName = playlist?.name,
        playlistUploader = playlist?.uploader,
        playlistUrl = playlist?.url,
        playlistCount = playlist?.videoCount,
    )
}
